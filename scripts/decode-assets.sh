#!/usr/bin/env bash
set -euo pipefail
mkdir -p app/src/main/res/drawable-nodpi
base64 --decode app/src/main/assets/user_icon.jpg.b64 > app/src/main/res/drawable-nodpi/user_icon.jpg
base64 --decode app/src/main/assets/moon_background.jpg.b64 > app/src/main/res/drawable-nodpi/moon_background.jpg
file app/src/main/res/drawable-nodpi/user_icon.jpg app/src/main/res/drawable-nodpi/moon_background.jpg
