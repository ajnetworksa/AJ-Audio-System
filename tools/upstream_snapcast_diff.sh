#!/bin/sh
# What changed in Music Assistant's own snapcast provider between two MA versions (replaces the old
# server/ajsnap-provider/upstream_snapcast copy). Read only. Port the useful changes into
# server/ha-addon/aj_music_assistant/aj/ajsnap/ and update aj/UPSTREAM_COMMIT.txt.
# usage: sh tools/upstream_snapcast_diff.sh 2.10.9 2.11.0
set -e
OLD=${1:?old MA tag}; NEW=${2:?new MA tag}; T=$(mktemp -d)
git clone -q --depth 1 --branch "$OLD" https://github.com/music-assistant/server.git "$T/old"
git clone -q --depth 1 --branch "$NEW" https://github.com/music-assistant/server.git "$T/new"
diff -ru "$T/old/music_assistant/providers/snapcast" "$T/new/music_assistant/providers/snapcast" || true
rm -rf "$T"
