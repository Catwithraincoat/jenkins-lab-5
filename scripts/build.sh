#!/bin/sh
set -eu
cd "$(dirname "$0")/.."

# Внутри контейнера уже есть CLI той же версии, что и сервер Jenkins.
docker compose exec -T jenkins sh -ec '
    export JENKINS_USER_ID=admin
    export JENKINS_API_TOKEN="$(cat /run/secrets/jenkins-password)"
    exec java -jar "$JENKINS_HOME"/war/WEB-INF/lib/cli-*.jar \
        -http -s http://127.0.0.1:8080/ build lab-5-build -s -v
'
curl -fsS "http://127.0.0.1:${APP_PORT:-8085}/health"
echo
