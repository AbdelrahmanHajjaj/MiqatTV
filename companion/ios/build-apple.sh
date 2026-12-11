#!/bin/sh
set -eu

cd "$SRCROOT/../.."
node companion/ios/check-ui.mjs
if [ "${OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED:-}" != YES ]; then
    ./gradlew -p companion/core -PmiqatApple=true embedAndSignAppleFrameworkForXcode
fi
node companion/ios/stage-resources.mjs "$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH"
cp "$MIQAT_SSH_ROOT"/Notices/*.txt "$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/Notices/"
cp "$MIQAT_ADB_CRYPTO_ROOT/Notices/BoringSSL.txt" "$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/Notices/"
