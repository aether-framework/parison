# syntax=docker/dockerfile:1
#
# The Parison server with the modules that ship with it.
#
# Nothing is compiled here: the image packages jars that are already built. They are expected in dist/, the
# server's parison-server-<version>-exec.jar and one parison-module-<name>-<version>.jar per module, as a GitHub
# release carries them. docs/docker.md shows how to build the image from a source checkout.
#
# The last stage only copies files, so an image for another processor architecture needs no emulation.

# The Java 25 runtime on Ubuntu 24.04, pinned to one build so that the same commit gives the same runtime.
ARG JAVA_IMAGE=eclipse-temurin:25.0.5.1_2-jre-noble

# ---------------------------------------------------------------------------------------------
# Checks and arranges the jars, on the architecture of the building machine.
# ---------------------------------------------------------------------------------------------
FROM --platform=$BUILDPLATFORM ${JAVA_IMAGE} AS layout

COPY dist/ /dist/

# An -api jar is a library for module authors and no module; one in the image would be listed as a broken module.
RUN set -eu; \
    mkdir -p /layout/modules /layout/data; \
    set -- /dist/parison-server-*-exec.jar; \
    if [ "$#" -ne 1 ] || [ ! -f "$1" ]; then echo "dist/ must hold exactly one server jar" >&2; exit 1; fi; \
    cp "$1" /layout/parison-server.jar; \
    for jar in /dist/parison-module-*.jar; do \
      case "$jar" in \
        *-api-[0-9]*.jar) echo "$jar is a library for module authors, not a module" >&2; exit 1 ;; \
      esac; \
      if [ ! -f "$jar" ]; then echo "dist/ holds no module jars" >&2; exit 1; fi; \
      cp "$jar" /layout/modules/; \
    done; \
    chmod 0644 /layout/parison-server.jar /layout/modules/*.jar

# ---------------------------------------------------------------------------------------------
# The image.
# ---------------------------------------------------------------------------------------------
FROM ${JAVA_IMAGE}

ARG VERSION=dev
ARG REVISION=unknown

LABEL org.opencontainers.image.title="Parison" \
      org.opencontainers.image.description="A self-hosted workshop for the raw data of game projects" \
      org.opencontainers.image.url="https://github.com/aether-framework/parison" \
      org.opencontainers.image.source="https://github.com/aether-framework/parison" \
      org.opencontainers.image.documentation="https://github.com/aether-framework/parison/blob/main/docs/docker.md" \
      org.opencontainers.image.vendor="Splatgames.de Software" \
      org.opencontainers.image.licenses="Apache-2.0" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}"

# The program belongs to root and the server cannot change it. Only data/ belongs to the server's user.
WORKDIR /opt/parison
COPY LICENSE NOTICE ./
COPY --chmod=0755 docker/healthcheck.sh ./
COPY --from=layout /layout/parison-server.jar ./
COPY --from=layout /layout/modules/ ./modules/
COPY --from=layout --chown=10001:10001 /layout/data/ ./data/

# A fixed number without a name, so the owner of the data is the same on every host and in every version.
USER 10001:10001

# The database file (unless PostgreSQL is configured), the stored files and the key that encrypts stored secrets.
VOLUME /opt/parison/data

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=10s --start-period=180s --start-interval=2s --retries=4 \
  CMD ["/opt/parison/healthcheck.sh"]

# Java is process 1 itself, so it receives the SIGTERM of a stop and closes the database. The heap may take 60 % of
# the container's memory limit; -Xmx in JAVA_TOOL_OPTIONS overrides it. What follows the image name is passed to the
# server, for example: admin reset-link <login name>.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60.0", "-jar", "parison-server.jar"]
