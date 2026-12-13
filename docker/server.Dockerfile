FROM debian:trixie-slim
RUN apt-get update \
    && apt-get install -y --no-install-recommends openssh-server python3-apt supervisor \
    && rm -rf /var/lib/apt/lists/* /etc/ssh/ssh_host_* \
    && mkdir -p /run/sshd

RUN touch -d @0 /var/lib/apt/lists

COPY docker/sshd.conf /etc/supervisor/conf.d/sshd.conf
CMD ["sh", "-ec", "install -D -m 0600 /keys/authorized_keys /root/.ssh/authorized_keys && ssh-keygen -A && exec supervisord -n -c /etc/supervisor/supervisord.conf"]
