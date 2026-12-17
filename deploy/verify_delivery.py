"""Verify an explicitly named local dev stack after smoke.py. Only counts are reported."""

import argparse
import json
import re
import secrets
import subprocess

from smoke import letter, request


def docker(*args):
    return subprocess.check_output(["docker", *args], stderr=subprocess.STDOUT)


def verify(project):
    containers = docker("ps", "--filter", f"label=com.docker.compose.project={project}", "-q").split()
    if not containers:
        raise RuntimeError("Start a local Vedu dev stack first")
    services = {
        row["Config"]["Labels"]["com.docker.compose.service"]: row
        for row in json.loads(docker("inspect", *containers))
    }
    assert set(services) == {"api", "worker", "nginx", "rabbitmq", "postgres", "redis", "minio", "mailpit"}
    for service, row in services.items():
        bindings = row["NetworkSettings"]["Ports"] or {}
        published = [address for entries in bindings.values() if entries for address in entries]
        if service in {"nginx", "mailpit"}:
            assert len(published) == 1 and published[0]["HostIp"] == "127.0.0.1"
        else:
            assert not published

    config = {name: dict(item.split("=", 1) for item in row["Config"]["Env"]) for name, row in services.items()}
    keys = ("JWT_SECRET", "EMAIL_ENCRYPTION_KEY", "EMAIL_IV_KEY", "OTP_SECRET", "WORKER_API_KEY",
            "REDIS_PASSWORD", "RABBITMQ_PASSWORD", "POSTGRES_PASSWORD", "MINIO_SECRET_KEY")
    api = config["api"]
    values = [api[key] for key in keys] + [config["minio"]["MINIO_ROOT_PASSWORD"]]
    assert len(set(values)) == len(values) and all(len(secret) >= 32 for secret in values)
    names = {api["POSTGRES_USER"], api["RABBITMQ_USER"], api["MINIO_ACCESS_KEY"],
             config["minio"]["MINIO_ROOT_USER"]}
    assert len(names) == 4 and names.isdisjoint({"", "guest", "postgres", "minioadmin", "admin"})
    assert not set(config["worker"]).intersection(set(keys) - {"WORKER_API_KEY", "RABBITMQ_PASSWORD"})
    assert api["POSTGRES_PASSWORD"] == config["postgres"]["POSTGRES_PASSWORD"]
    assert api["RABBITMQ_PASSWORD"] == config["rabbitmq"]["RABBITMQ_DEFAULT_PASS"]
    assert api["REDIS_PASSWORD"] == config["redis"]["REDISCLI_AUTH"]
    assert api["WORKER_API_KEY"] == config["worker"]["WORKER_API_KEY"]
    print("SR-24: only nginx and Mailpit on loopback, ten distinct secrets, separate storage accounts")

    assert api["SERVER_SSL_ENABLED"] == "true"
    assert config["worker"]["API_INTERNAL_URL"] == "https://api:8080"
    assert config["worker"]["API_CA_CERT"] == "/run/vedu/ca.pem"
    nginx = docker("exec", services["nginx"]["Id"], "nginx", "-T")
    assert b"proxy_pass https://api:8080;" in nginx and b"proxy_ssl_verify on;" in nginx
    assert b"proxy_ssl_name api;" in nginx and b"proxy_ssl_trusted_certificate " in nginx
    print("SR-15: HTTPS for Spring Boot, upstream certificate verification and worker trust configured")

    username = "smoke-" + secrets.token_hex(6)
    email = username + "@example.org"
    password = secrets.token_hex(12)
    challenge = request("/api/auth/register", {
        "username": username, "email": email, "displayName": "Check", "password": password
    }, status=202)
    otp = re.search(r"\b\d{6}\b", letter(email, "Код подтверждения")).group(0)
    tokens = request("/api/auth/verify", {"challengeId": challenge["challengeId"], "code": otp})
    request("/api/user", token=tokens["accessToken"])
    request("/api/auth/logout", {"refreshToken": tokens["refreshToken"]}, status=204)
    secrets_to_check = values + [email, password, otp, tokens["accessToken"], tokens["refreshToken"]]
    patterns = [rb"smoke-[a-f0-9]+@example\.org", rb"eyJ[\w-]+\.[\w-]+\.[\w-]+", rb"x-amz-signature="]
    for service, row in services.items():
        logs = docker("logs", row["Id"])
        if any(secret.encode() in logs for secret in secrets_to_check) or any(
                re.search(pattern, logs, flags=re.IGNORECASE) for pattern in patterns):
            raise RuntimeError(f"Sensitive test data found in {service} logs")
    print("SR-13: no test email, password, OTP, JWT, signed URL or configured secret matched in eight service logs")


if __name__ == "__main__":
    args = argparse.ArgumentParser()
    args.add_argument("--project", required=True, help="Local Docker Compose project created for this test")
    verify(args.parse_args().project)
