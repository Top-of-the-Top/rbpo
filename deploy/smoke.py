"""Run against the isolated dev compose stack with a fresh Mailpit inbox."""

import base64
import hashlib
from http.client import HTTPConnection
import json
import os
import re
import secrets
import socket
import ssl
import time
from urllib.parse import urlsplit

TLS = ssl.create_default_context(cafile=os.getenv("VEDU_CA", ".local/tls/cert.pem"))
PORT = int(os.getenv("VEDU_HTTPS_PORT", 443))
MAIL_PORT = int(os.getenv("VEDU_MAILPIT_PORT", 8025))


def request(path, data=None, token=None, method=None, status=200, headers=None, raw=False):
    uri = urlsplit(path)
    host = uri.hostname or "localhost"
    assert host in {"localhost", "uploads.localhost"}
    sock = socket.create_connection(("127.0.0.1", PORT), timeout=15)
    http = HTTPConnection(host, 443)
    http.sock = TLS.wrap_socket(sock, server_hostname=host)
    fields = {"Host": host, **(headers or {})}
    if token:
        fields["Authorization"] = "Bearer " + token
    if isinstance(data, dict):
        data = json.dumps(data).encode()
        fields["Content-Type"] = "application/json"
    try:
        http.request(method or ("POST" if data is not None else "GET"),
                     uri.path + ("?" + uri.query if uri.query else ""), data, fields)
        response = http.getresponse()
        payload = response.read()
        if response.status not in (status if isinstance(status, tuple) else (status,)):
            raise AssertionError(f"{uri.path} returned {response.status}, expected {status}")
        if raw:
            return response.headers, payload
        if payload and "application/json" in response.getheader("Content-Type", ""):
            return json.loads(payload)
    finally:
        http.close()


def mailbox(path):
    http = HTTPConnection("127.0.0.1", MAIL_PORT, timeout=5)
    try:
        http.request("GET", "/api/v1/" + path)
        response = http.getresponse()
        assert response.status == 200
        return json.loads(response.read())
    finally:
        http.close()


def letter(address, topic, timeout=20):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        for msg in mailbox("messages?limit=100")["messages"]:
            if msg["To"][0]["Address"] == address and topic in msg["Subject"]:
                return mailbox("message/" + msg["ID"])["Text"]
        time.sleep(0.25)
    raise AssertionError("Expected message not received by local Mailpit")


def register(password=None):
    username = "smoke-" + secrets.token_hex(6)
    email = username + "@example.org"
    challenge = request("/api/auth/register", {
        "username": username, "email": email, "displayName": "Smoke", "password": password or secrets.token_hex(12)
    }, status=202)
    assert "accessToken" not in challenge
    text = letter(email, "Код подтверждения")
    code = re.search(r"\b\d{6}\b", text).group(0)
    tokens = request("/api/auth/verify", {"challengeId": challenge["challengeId"], "code": code})
    return username, email, tokens["accessToken"]


def multipart(files, owner, member):
    parts = [b"a" * (8 * 1024 * 1024 - 1) + b"\xe2", b"\x82\xac" + b"\n" * 137]
    size = sum(map(len, parts))
    session = request(files, {"name": "multipart.txt", "size": size}, owner, status=201)
    assert session["partCount"] == 2
    item = files + "/" + session["id"]
    hashes = [{"number": number, "checksum": base64.b64encode(hashlib.sha256(body).digest()).decode()}
              for number, body in enumerate(parts, 1)]
    links = request(item + "/parts", {"parts": hashes}, owner)
    assert [part["contentLength"] for part in links] == [len(part) for part in parts]
    rebound = {"number": 1, "checksum": hashes[1]["checksum"]}
    request(item + "/parts", {"parts": [rebound]}, owner, status=400)
    tags = []
    for link in reversed(links):
        data = parts[link["number"] - 1]
        headers = {"x-amz-checksum-sha256": link["checksum"]}
        request(link["url"], data[:1], method="PUT", headers=headers, status=(400, 403))
        response, _ = request(link["url"], data, method="PUT", headers=headers, raw=True)
        tags.append({"number": link["number"], "etag": response["ETag"]})
    request(item + "/complete", {"parts": tags}, owner, status=400)
    tags.reverse()
    request(item + "/complete", {"parts": tags}, member, status=404)
    for _ in range(2):
        result = request(item + "/complete", {"parts": tags}, owner)
        assert result["id"] == session["id"] and result["size"] == size
    assert len(request(files, token=member)) == 1
    _, body = request(item + "/download", token=member, raw=True)
    assert body == b"".join(parts)
    request(item, token=owner, method="DELETE", status=204)
    print("Two-part PUT, length and digest binding, ETag ordering and byte-for-byte download passed")


def run():
    assert request("/v3/api-docs")["paths"].get("/api/teams")
    request("/internal/mail/otp/unknown", {}, status=404)
    _, _, author = register()
    username, address, worker = register()
    viewer_name, _, viewer = register()
    print("OTP and verification for three accounts, private route blocked")
    team = request("/api/teams", {"name": "Smoke"}, author, status=201)["id"]
    root = f"/api/teams/{team}"
    assignee = request(root + "/members", {"username": username}, author, status=201)["id"]
    observer = request(root + "/members", {"username": viewer_name}, author, status=201)["id"]
    title = "Delivery smoke " + secrets.token_hex(4)
    task = request(root + "/tasks", {"title": title, "description": "", "assigneeId": assignee},
                   author, status=201)["id"]
    assert title in letter(address, "назначена задача")
    print("Task assignment via transactional outbox and SMTP")
    files = root + f"/tasks/{task}/attachments"
    content = b"<script>example()</script>"
    upload = {"name": "example.html", "size": len(content)}
    request(files, upload, viewer, status=403)
    session = request(files, upload, author, status=201)
    item = files + "/" + session["id"]
    digest = base64.b64encode(hashlib.sha256(content).digest()).decode()
    parts = {"parts": [{"number": 1, "checksum": digest}]}
    request(item + "/parts", parts, worker, status=404)
    link = request(item + "/parts", parts, author)[0]["url"]
    headers = {"x-amz-checksum-sha256": digest}
    request(link, method="GET", status=405)
    request(link, b"x" * len(content), method="PUT", headers=headers, status=(400, 403))
    response, _ = request(link, content, method="PUT", headers=headers, raw=True)
    tags = {"parts": [{"number": 1, "etag": response["ETag"]}]}
    for _ in range(2):
        assert request(item + "/complete", tags, author)["id"] == session["id"]
    assert len(request(files, token=viewer)) == 1
    details = request("/api/graphql", {
        "query": "query Card($team:ID!,$task:ID!) { task(teamId:$team,taskId:$task) { attachments { id name size } } }",
        "variables": {"team": team, "task": task}
    }, viewer)
    assert "errors" not in details
    assert details["data"]["task"]["attachments"][0]["id"] == session["id"]
    response, body = request(item + "/download", token=viewer, raw=True)
    assert body == content and response["Content-Disposition"].startswith("attachment")
    assert response["X-Content-Type-Options"] == "nosniff"
    request(item, token=worker, method="DELETE", status=403)
    request(root + "/members/" + observer, token=author, method="DELETE", status=204)
    request(item + "/download", token=viewer, status=404)
    request(item, token=author, method="DELETE", status=204)
    assert not request(files, token=worker)
    cancelled = request(files, upload, worker, status=201)["id"]
    request(files + "/" + cancelled + "/upload", token=worker, method="DELETE", status=204)
    request(files + "/" + cancelled + "/parts", parts, worker, status=404)
    print("All seven attachment operations, checksum, roles and membership revocation passed")
    multipart(files, author, worker)


if __name__ == "__main__":
    run()
