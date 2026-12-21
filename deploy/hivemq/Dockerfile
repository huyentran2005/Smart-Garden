FROM alpine:3.23 AS extension
ADD https://github.com/hivemq/hivemq-file-rbac-extension/releases/download/4.6.17/hivemq-file-rbac-extension-4.6.17.zip /tmp/file-rbac.zip
RUN unzip -q /tmp/file-rbac.zip -d /tmp/extensions \
    && rm -f /tmp/extensions/hivemq-file-rbac-extension/conf/credentials.xml

FROM hivemq/hivemq-ce:2026.5
USER root
RUN rm -rf /opt/hivemq/extensions/hivemq-allow-all-extension
COPY --from=extension --chown=10000:0 /tmp/extensions/hivemq-file-rbac-extension/ /opt/hivemq/extensions/hivemq-file-rbac-extension/
COPY --chown=10000:0 extension-config.xml /opt/hivemq/extensions/hivemq-file-rbac-extension/conf/config.xml
USER 10000
