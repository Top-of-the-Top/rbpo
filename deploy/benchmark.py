"""Small local HTTPS benchmark for the dev stack. Creates synthetic profiles and a temporary 256 MiB attachment."""

import base64
import hashlib
import math
import secrets
import threading
import time
from concurrent.futures import ThreadPoolExecutor

from smoke import register, request


QUERY = """query OpenBoard($team: ID!, $columns: [BoardColumnInput!]) {
  board(teamId: $team, columns: $columns) {
    columns {
      status
      cards {
        nodes { id title version assignee { id username } }
        pageInfo { endCursor hasNextPage }
      }
    }
  }
}"""


def board(token, team, cursor=None):
    variables = {"team": team}
    if cursor:
        variables["columns"] = [{"status": "TODO", "first": 20, "after": cursor}]
    result = request("/api/graphql", {"query": QUERY, "variables": variables}, token)
    assert "errors" not in result
    columns = result["data"]["board"]["columns"]
    assert len(columns) == (1 if cursor else 4)
    cards = next(c["cards"] for c in columns if c["status"] == "TODO")
    assert len(cards["nodes"]) == (4 if cursor else 20)
    return cards["pageInfo"]["endCursor"]


def measure(label, count, operation):
    def one(index):
        started = time.monotonic()
        code = "ok"
        try:
            operation(index)
        except AssertionError as error:
            code = "429" if "returned 429" in str(error) else "error"
        except (OSError, KeyError, TypeError):
            code = "error"
        return (time.monotonic() - started) * 1000, code

    with ThreadPoolExecutor(max_workers=2) as pool:
        started = time.monotonic()
        result = list(pool.map(one, range(count)))
        elapsed = time.monotonic() - started
    values = sorted(delay for delay, code in result if code == "ok")
    slow = values[math.ceil(0.95 * len(values)) - 1] if values else float("nan")
    limited = sum(code == "429" for _, code in result)
    print(f"{label}: {count} requests, {len(values) / elapsed:.1f} successful RPS, "
          f"p95 {slow:.1f} ms, 429 {limited}, other errors {count - limited - len(values)}", flush=True)


def upload(token, file_root, started):
    chunk = b"A" * (8 * 1024 * 1024)
    digest = base64.b64encode(hashlib.sha256(chunk).digest()).decode()
    upload = request(file_root, {"name": "synthetic.txt", "size": len(chunk) * 32}, token, status=201)
    item = file_root + "/" + upload["id"]
    parts = request(item + "/parts", {
        "parts": [{"number": i, "checksum": digest} for i in range(1, 33)]
    }, token)

    def transfer(part):
        headers, _ = request(part["url"], chunk, method="PUT",
                             headers={"x-amz-checksum-sha256": digest}, raw=True)
        return {"number": part["number"], "etag": headers["ETag"]}

    start = time.monotonic()
    with ThreadPoolExecutor(max_workers=3) as pool:
        pending = []
        for i, part in enumerate(parts):
            time.sleep(max(0, start + 0.4 * (i // 3) - time.monotonic()))
            pending.append(pool.submit(transfer, part))
            started.set()
        tags = [future.result() for future in pending]
    sent = time.monotonic()
    request(item + "/complete", {"parts": tags}, token)
    print(f"256 MiB PUT {sent-start:.2f} s, verify {time.monotonic()-sent:.2f} s", flush=True)
    request(item, token=token, method="DELETE", status=204)
    return sent


def run():
    _, _, author = register()
    name, _, worker = register()
    request("/api/user/notifications", {"notificationsEnabled": False}, worker, "PUT")
    team = request("/api/teams", {"name": "Benchmark"}, author, status=201)["id"]
    root = "/api/teams/" + team
    member = request(root + "/members", {"username": name}, author, status=201)["id"]
    for i in range(24):
        task = request(root + "/tasks", {"title": f"Task {i}", "description": "", "assigneeId": member},
                       author, status=201)["id"]
    cursor = board(author, team)
    assert cursor
    for _ in range(5):
        board(author, team)
        board(worker, team, cursor)
    accounts = []
    for _ in range(24):
        password = secrets.token_hex(12)
        username, _, _ = register(password)
        accounts.append({"username": username, "password": password})

    def sample(prefix):
        measure(prefix + " login", len(accounts),
                lambda i: request("/api/auth/login", accounts[i], status=202))
        measure(prefix + " board", 96, lambda i: board((author, worker)[i % 2], team))
        measure(prefix + " TODO page", 96, lambda i: board((author, worker)[i % 2], team, cursor))

    sample("idle")
    started = threading.Event()
    with ThreadPoolExecutor(max_workers=1) as pool:
        transfer = pool.submit(upload, author, root + f"/tasks/{task}/attachments", started)
        if not started.wait(timeout=10):
            transfer.result()
            raise TimeoutError("Upload did not start")
        sample("upload")
        sampled = time.monotonic()
        sent = transfer.result()
        print(f"Last PUT finished {sent-sampled:.2f} s after the last sample")


if __name__ == "__main__":
    run()
