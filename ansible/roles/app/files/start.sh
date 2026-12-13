#!/bin/sh
set -eu

cd /opt/spring-health
exec /usr/bin/java -jar app.jar --spring.config.location=file:./application.properties
