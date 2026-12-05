FROM eclipse-temurin:21-jre

RUN useradd --system --no-create-home --shell /usr/sbin/nologin moneta
COPY build/install/server /app
RUN mkdir -p /var/lib/moneta/reports && chown moneta:moneta /var/lib/moneta/reports
USER moneta
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/v1/health || exit 1
ENTRYPOINT ["/app/bin/server"]
