#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
umask 077
dir="${1:-.local}"
mkdir "$dir"
mkdir "$dir/tls" "$dir/internal"
openssl req -x509 -newkey rsa:3072 -nodes -days 30 -subj '/CN=localhost' \
    -addext "subjectAltName=DNS:localhost,DNS:uploads.localhost" \
    -keyout "$dir/tls/key.pem" -out "$dir/tls/cert.pem"
openssl req -x509 -newkey rsa:3072 -nodes -days 30 -subj '/CN=Vedu Dev CA' \
    -addext "basicConstraints=critical,CA:TRUE,pathlen:0" \
    -addext "keyUsage=critical,keyCertSign,cRLSign" \
    -keyout "$dir/ca.key" -out "$dir/internal/ca.pem"
openssl req -new -newkey rsa:3072 -nodes -subj '/CN=api' \
    -keyout "$dir/internal/key.pem" -out "$dir/api.csr"
printf '%s\n' 'subjectAltName=DNS:api,DNS:localhost' 'basicConstraints=critical,CA:FALSE' \
    'keyUsage=critical,digitalSignature,keyEncipherment' 'extendedKeyUsage=serverAuth' > "$dir/api.ext"
openssl x509 -req -in "$dir/api.csr" -CA "$dir/internal/ca.pem" -CAkey "$dir/ca.key" \
    -CAcreateserial -out "$dir/internal/cert.pem" -days 30 -sha256 -extfile "$dir/api.ext"
chmod 644 "$dir/internal/ca.pem" "$dir/internal/cert.pem"
chmod 640 "$dir/internal/key.pem"
sed -e "s|^TLS_DIR=.*|TLS_DIR=$dir/tls|" \
    -e "s|^INTERNAL_TLS_DIR=.*|INTERNAL_TLS_DIR=$dir/internal|" \
    -e "s|^INTERNAL_TLS_GID=.*|INTERNAL_TLS_GID=$(id -g)|" \
    -e "s|^POSTGRES_PASSWORD=.*|POSTGRES_PASSWORD=$(openssl rand -hex 32)|" \
    -e "s|^REDIS_PASSWORD=.*|REDIS_PASSWORD=$(openssl rand -hex 32)|" \
    -e "s|^RABBITMQ_PASSWORD=.*|RABBITMQ_PASSWORD=$(openssl rand -hex 32)|" \
    -e "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -base64 32)|" \
    -e "s|^OTP_SECRET=.*|OTP_SECRET=$(openssl rand -base64 32)|" \
    -e "s|^WORKER_API_KEY=.*|WORKER_API_KEY=$(openssl rand -hex 32)|" \
    -e "s|^EMAIL_ENCRYPTION_KEY=.*|EMAIL_ENCRYPTION_KEY=$(openssl rand -base64 32)|" \
    -e "s|^EMAIL_IV_KEY=.*|EMAIL_IV_KEY=$(openssl rand -base64 32)|" \
    -e "s|^MINIO_ROOT_PASSWORD=.*|MINIO_ROOT_PASSWORD=$(openssl rand -hex 32)|" \
    -e "s|^MINIO_SECRET_KEY=.*|MINIO_SECRET_KEY=$(openssl rand -hex 32)|" \
    .env.example > "$dir/dev.env"
