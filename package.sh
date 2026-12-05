#!/bin/sh
# Builds this project's app with the RenGL packager. The settings are in rengl-package.properties.
# The packager is found in this order:
#   1. the RENGL_PACKAGER environment variable (the rengl-packager folder of your RenGL checkout)
#   2. a RenGL checkout next to this project: ../RenGL/rengl-packager
# Parameters pass through: ./package.sh -Installer true   or   ./package.sh -Platform macos-arm64
here=$(cd "$(dirname "$0")" && pwd)
packager=${RENGL_PACKAGER:-$here/../RenGL/rengl-packager}
if [ ! -f "$packager/package-app.sh" ]; then
    echo "Could not find the RenGL packager at \"$packager\"." >&2
    echo "Set RENGL_PACKAGER to the rengl-packager folder of your RenGL checkout, or clone RenGL next to this project." >&2
    exit 1
fi
# package-app.sh reads RENGL_PACKAGER as the path of the packager jar, not the folder.
unset RENGL_PACKAGER
cd "$here" && exec sh "$packager/package-app.sh" "$@"
