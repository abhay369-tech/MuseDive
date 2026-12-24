#!/bin/sh
# MuseDive note: gradle-wrapper.jar binary is file me nahi hai (yahan Java
# nahi tha, isliye jar ban nahi sakta tha — nakli jar nahi joda).
# AntiGem/Android Studio me project khulte hi wrapper ban jayega, ya
# system gradle ho to: gradle wrapper --gradle-version 8.7
if command -v gradle >/dev/null 2>&1; then exec gradle "$@"; fi
echo "Gradle nahi mila. AntiGem/Android Studio me project kholo, wrapper khud banega." >&2
exit 1
