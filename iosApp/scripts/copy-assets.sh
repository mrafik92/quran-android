#!/bin/sh
# Xcode build phase: copies the Android app's assets into the bundle at the same relative paths, under assets/,
# so the shared code reads them as it does from the APK. The git-ignored local Madani, passage and recitation
# assets are copied when present; they may be symlinks, which are followed.
set -eu

source_assets="$SRCROOT/../app/src/main/assets"
bundle="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH"
assets="$bundle/assets"
mkdir -p "$assets" "$bundle/fonts"

for file in quran-uthmani.txt quran-data.xml amiri-quran-OFL.txt; do
    rsync -t "$source_assets/$file" "$assets/$file"
done
# The interface font Android has as its system Arabic face, with its licence. Amiri Quran comes with the shared
# code's Compose resources.
rsync -t "$SRCROOT"/fonts/* "$bundle/fonts/"
rm -f "$bundle/fonts/amiri_quran.ttf"

for directory in madani-local thematic-local recitation-local; do
    if [ -d "$source_assets/$directory/" ]; then
        rsync -rtL --delete "$source_assets/$directory/" "$assets/$directory/"
    else
        rm -rf "$assets/$directory"
    fi
done
