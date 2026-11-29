FROM python:3.12-slim-bookworm
ARG TUNNEL_VERSION=v0.0.21
RUN apt-get update && apt-get install -y --no-install-recommends adb openssh-client sshpass curl unzip ca-certificates bash tini && rm -rf /var/lib/apt/lists/*
RUN set -eu; arch="$(dpkg --print-architecture)"; case "$arch" in amd64|arm64) ;; *) exit 2 ;; esac; \
    archive="tunnel-client-${TUNNEL_VERSION}-linux-${arch}.zip"; \
    base="https://github.com/openai/tunnel-client/releases/download/$TUNNEL_VERSION"; \
    mkdir /tmp/tunnel; cd /tmp/tunnel; curl -fsSLO "$base/$archive"; curl -fsSLO "$base/SHA256SUMS.txt"; \
    grep -F "$archive" SHA256SUMS.txt | sha256sum --check --strict; unzip -q "$archive"; \
    binary="$(find . -type f -name tunnel-client -print -quit)"; test -n "$binary"; \
    install -m 0755 "$binary" /usr/local/bin/tunnel-client; cd /; rm -rf /tmp/tunnel
RUN pip install --no-cache-dir 'mcp>=1.20,<2' && useradd -m -u 10001 mcpuser
WORKDIR /app
COPY server.py bridge.sh run-service.sh /app/
USER mcpuser
ENV HOME=/home/mcpuser PYTHONUNBUFFERED=1
ENTRYPOINT ["/usr/bin/tini","--","bash","/app/run-service.sh"]
HEALTHCHECK --interval=30s --timeout=8s --start-period=90s CMD adb -s localhost:54231 get-state | grep -qx device
