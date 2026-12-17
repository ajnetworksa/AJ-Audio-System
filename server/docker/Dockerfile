# AJ Music Assistant = official image + ajsnap provider + patches (D-008)
# build (from the server/ folder):  docker build -f docker/Dockerfile -t aj-music-assistant:2.10.16 .
ARG MA_VERSION=2.10.16
FROM ghcr.io/music-assistant/server:${MA_VERSION}
# one copy of our providers: the add-on folder (same files the Home Assistant add-on builds from)
COPY ha-addon/aj_music_assistant/aj /tmp/aj
RUN sh /tmp/aj/install_ajsnap.sh /tmp/aj && rm -rf /tmp/aj
LABEL org.opencontainers.image.title="AJ Music Assistant" org.opencontainers.image.vendor="AJ Network Solutions"
