#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
umask 077
mkdir -p .lab
for name in jenkins-password nexus-password nexus-admin-password sonar-admin-password; do
    if [ ! -s ".lab/$name" ]; then
        python3 -c 'import secrets; print("Aa1-" + secrets.token_hex(20))' > ".lab/$name"
    fi
done
if [ ! -s .lab/id_ed25519 ]; then
    ssh-keygen -q -t ed25519 -C jenkins-lab-5 -N '' -f .lab/id_ed25519
fi
ssh-keygen -y -f .lab/id_ed25519 > .lab/id_ed25519.pub
chmod 644 .lab/id_ed25519.pub

docker compose up -d --build nexus sonar app
NEXUS_ADMIN_PASSWORD="$(cat .lab/nexus-admin-password)" \
NEXUS_PASSWORD="$(cat .lab/nexus-password)" \
SONAR_ADMIN_PASSWORD="$(cat .lab/sonar-admin-password)" \
NEXUS_URL="http://127.0.0.1:${NEXUS_PORT:-8081}" \
SONAR_URL="http://127.0.0.1:${SONAR_PORT:-9000}" \
    python3 scripts/configure.py
docker compose up -d --build jenkins
