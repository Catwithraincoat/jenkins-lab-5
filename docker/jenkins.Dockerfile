FROM maven:3.9-eclipse-temurin-21 AS maven
FROM jenkins/jenkins:2.580.3-jdk21

COPY docker/plugins.txt /tmp/plugins.txt
ARG PLUGIN_MIRROR=https://mirror.yandex.ru/mirrors/jenkins/plugins
RUN jenkins-plugin-cli --plugin-file /tmp/plugins.txt --latest false \
    --jenkins-update-center-download-url "$PLUGIN_MIRROR"

USER root
RUN apt-get update && apt-get install -y --no-install-recommends ansible-core \
    && rm -rf /var/lib/apt/lists/*
COPY --from=maven /usr/share/maven /opt/maven
ENV PATH="/opt/maven/bin:${PATH}"
ARG ALLURE_VERSION=2.46.2
RUN curl -fsSL --retry 3 -o /tmp/allure.tgz \
    "https://repo.maven.apache.org/maven2/io/qameta/allure/allure-commandline/${ALLURE_VERSION}/allure-commandline-${ALLURE_VERSION}.tgz" \
    && echo '83021e2c02e9a3487df249ef7bbf51c1b9f23b722bd288c6d1785609303e0df8  /tmp/allure.tgz' | sha256sum -c - \
    && mkdir /opt/allure && tar xzf /tmp/allure.tgz -C /opt/allure --strip-components=1 \
    && rm /tmp/allure.tgz
USER jenkins
