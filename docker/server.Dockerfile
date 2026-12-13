FROM debian:trixie-slim
RUN apt-get update \
    && apt-get install -y --no-install-recommends openssh-server python3-apt supervisor \
    && rm -rf /var/lib/apt/lists/* /etc/ssh/ssh_host_* \
    && mkdir -p /run/sshd

# Ansible проверяет свежесть кеша по дате каталога даже после очистки списков.
RUN touch -d @0 /var/lib/apt/lists

COPY docker/sshd.conf /etc/supervisor/conf.d/sshd.conf
CMD ["sh", "-ec", "ssh-keygen -A && exec supervisord -n -c /etc/supervisor/supervisord.conf"]
