FROM cgr.dev/chainguard/minio-client@sha256:691a77d4c8d07b48e5a3a7c5b0fb33345ac405c5dfc925ba2daeb6b55f117fc9 AS client
FROM nginx:stable-alpine@sha256:83cc137be6094da4a311e2882a048eb15d463ff06250f4c05dd611d27468bdce
COPY --from=client /usr/bin/mc /usr/local/bin/mc
COPY bootstrap.sh policy.json /opt/minio/
ENTRYPOINT ["/bin/sh", "/opt/minio/bootstrap.sh"]
