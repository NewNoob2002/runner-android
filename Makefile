APP_ID = com.newnoob.runnergt.android
MAIN_ACTIVITY = $(APP_ID)/com.wycstudios.runner.android.MainActivity
DEBUG_APK = app/build/outputs/apk/debug/app-debug.apk
GRADLEW = ./gradlew

JAVA_HOME ?= $(shell /usr/libexec/java_home -v 21 2>/dev/null || echo $(firstword $(wildcard /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home)))
ANDROID_HOME ?= $(HOME)/Library/Android/sdk
export JAVA_HOME
export ANDROID_HOME
export PATH := $(JAVA_HOME)/bin:$(ANDROID_HOME)/platform-tools:$(PATH)

SHELL := /bin/bash -e -o pipefail

.PHONY: build release test lint verify emu device clean fixtures

define check_gradlew
	@if [ ! -x "$(GRADLEW)" ]; then \
		echo "Missing $(GRADLEW). Install JDK 21 + Gradle (or open in Android Studio) and run 'gradle wrapper --gradle-version 9.3.1'." >&2; \
		exit 1; \
	fi
endef

build:
	$(check_gradlew)
	$(GRADLEW) :app:assembleDebug

release:
	$(check_gradlew)
	$(GRADLEW) :app:assembleRelease

test:
	$(check_gradlew)
	$(GRADLEW) :app:testDebugUnitTest

lint:
	$(check_gradlew)
	$(GRADLEW) :app:lintDebug

verify:
	$(check_gradlew)
	$(GRADLEW) :app:assembleDebug :app:testDebugUnitTest :app:lintDebug

# Builds Debug, installs on a running Android emulator and launches it.
# Pick a specific emulator with DEVICE=emulator-5554.
emu: build
	@serial='$(DEVICE)'; [ -n "$$serial" ] || serial=$$(adb devices | awk 'NR>1 && $$2=="device" && $$1 ~ /^emulator-/ {print $$1; exit}'); \
	if [ -z "$$serial" ]; then echo "No running Android emulator found (check 'adb devices')." >&2; exit 1; fi; \
	if [[ "$$serial" != emulator-* ]]; then echo "make emu requires an emulator serial." >&2; exit 1; fi; \
	adb -s "$$serial" install -r $(DEBUG_APK); \
	adb -s "$$serial" shell am start -n $(MAIN_ACTIVITY)

# Builds Debug, installs on a connected physical Android device (USB or Wireless ADB) and launches it.
# Pick a specific device with DEVICE=<serial>; set LOGCAT=1 to stream logs.
device: build
	@serial='$(DEVICE)'; [ -n "$$serial" ] || serial=$$(adb devices | awk 'NR>1 && $$2=="device" && $$1 !~ /^emulator-/ {print $$1; exit}'); \
	if [ -z "$$serial" ]; then echo "No reachable physical Android device. Connect via USB or Wireless ADB, or set DEVICE=<serial>." >&2; exit 1; fi; \
	adb -s "$$serial" install -r $(DEBUG_APK); \
	adb -s "$$serial" shell am start -n $(MAIN_ACTIVITY); \
	if [ -n "$(LOGCAT)" ]; then adb -s "$$serial" logcat --pid=$$(adb -s "$$serial" shell pidof -s $(APP_ID)); fi

fixtures:
	python3 scripts/copy-companion-fixtures.py

clean:
	$(check_gradlew)
	$(GRADLEW) clean
