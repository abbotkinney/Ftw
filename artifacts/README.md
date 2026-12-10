# FTW deliverables

These files are build or handoff artifacts. They are not source dependencies for the Gradle build.

- `android-camera-debug.apk`: debug APK from the FTW Ring Android camera module.
- `ftw-connectivity-module.zip`: supplied connectivity-module handoff ZIP.
- `ftw-connectivity-android-debug.aar`: AAR extracted from the supplied ZIP.
- `ftw-connectivity-core.jar`: core JAR extracted from the supplied ZIP.

The canonical source is under `core/`, `android/`, and `android-camera/`. Do not copy generated APKs, AARs, or JARs back into those source directories.
