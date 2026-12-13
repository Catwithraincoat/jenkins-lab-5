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

docker compose up -d --build --wait --wait-timeout 120 nexus sonar app
NEXUS_ADMIN_PASSWORD="$(cat .lab/nexus-admin-password)" \
NEXUS_PASSWORD="$(cat .lab/nexus-password)" \
SONAR_ADMIN_PASSWORD="$(cat .lab/sonar-admin-password)" \
NEXUS_URL="http://127.0.0.1:${NEXUS_PORT:-8081}" \
SONAR_URL="http://127.0.0.1:${SONAR_PORT:-9000}" \
    python3 scripts/configure.py
# При замене токена обновляем bind mount и Jenkins Credentials. Данные хранятся в томе.
docker compose up -d --build --force-recreate jenkins

url="http://127.0.0.1:${JENKINS_PORT:-8090}"
for attempt in $(seq 1 90); do
    if curl -fs -u "admin:$(cat .lab/jenkins-password)" "$url/job/lab-5-build/api/json" > /dev/null &&
       curl -fs -u "admin:$(cat .lab/jenkins-password)" "$url/job/lab-5-deploy/api/json" > /dev/null; then
        echo "Jenkins готов. Откройте $url или выполните ./scripts/build.sh"
        exit 0
    fi
    sleep 2
done
echo "Не удалось получить задания. Проверьте docker compose logs jenkins" >&2
exit 1
