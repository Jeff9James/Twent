
yesbased on **Jetpack Compose** now Android appontemplate。


✅ **Jetpack Compose** - nowlight UI
✅ **Material Design 3** - latest
✅ **Kotlin** - 100% Kotlin
✅ **Gradle Version Catalog** - dependent
✅ **oni.e.** - includingcompleteitemend


```
android-project/
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/java/myapplication/
│ │ │ │ ├── MainActivity.kt # Activity
│   │   │   │   └── ui/theme/
│ │ │ │ ├── Color.kt #
│ │ │ │ ├── Theme.kt # configuration
│ │ │ │ └── Type.kt # configuration
│ │ │ ├── res/ # file
│   │   │   └── AndroidManifest.xml          # appclearsimple
│   │   ├── androidTest/                     # Androidtest
│ │ └── test/ # simpletest
│   ├── build.gradle.kts                     # Appmoduleconfiguration
│ └── proguard-rules.pro #
├── gradle/
│ ├── libs.versions.toml # dependentversion
│   └── wrapper/                             # Gradle Wrapper
├── build.gradle.kts # itemlevelconfiguration
├── settings.gradle.kts # itemsettings
├── gradle.properties                        # Gradleproperty
├── gradlew / gradlew.bat                    # Gradlecommand
└── .gitignore                               # Gitignore
```

## 🛠️ faststart

- ✅ **JDK 8+** (recommended JDK 17)
- ✅ **Gradle** (alreadyincluding Wrapper)
- ✅ **Android SDK** (optional，used forcompletecompile)


- 🔧 **initialize Gradle Wrapper** - nextusing
- 🔨 **builditem** - compileitem
- 🧹 **cleanupbuild** - cleanupbuildcache
- 📋 **task** - outavailabletask

```bash
# Linux/Mac
./gradlew build # builditem
./gradlew assembleDebug # Debug APK
./gradlew installDebug       # installtodevice
./gradlew clean              # cleanupbuild

# Windows
gradlew.bat build
gradlew.bat assembleDebug
```

```
app/build/outputs/apk/debug/app-debug.apk
```


itemusing **Gradle Version Catalog** dependentversion。

in `gradle/libs.versions.toml` medium：

```toml
[versions]
agp = "8.6.0"
kotlin = "1.9.0"
compose-bom = "2024.04.01"

[libraries]
androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "coreKtx" }
androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
```

### addnewdependent
1. in `gradle/libs.versions.toml` mediumaddversionand
2. in `app/build.gradle.kts` mediumreference：
   ```kotlin
   dependencies {
       implementation(libs.your.library.name)
   }
   ```

## 🎨 customapp

edit `app/src/main/res/values/strings.xml`：
```xml
<string name="app_name">youapp</string>
```

1. update `app/build.gradle.kts` medium `namespace` and `applicationId`
2. `java/com/java/myapplication` directoryend
3. update `AndroidManifest.xml` mediumreference

edit `app/src/main/java/.../ui/theme/Color.kt`：
```kotlin
val Purple80 = Color(0xFFD0BCFF) // foryou
```


current `MainActivity.kt` includingsimplesimple Greeting ：

```kotlin
@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier
    )
}
```

youcanwith：
- addmore Composable function
- using Material3 component
- actuallynow（recommendedusing Navigation Compose）
- done ViewModel、Repository etc.component


```bash
./gradlew tasks # availabletask
./gradlew clean              # cleanupbuild
./gradlew build              # completebuild
./gradlew assembleDebug      # buildDebug APK
./gradlew assembleRelease    # buildRelease APK
./gradlew installDebug       # installDebugtodevice
./gradlew test # simpletest
./gradlew connectedAndroidTest # Androidtest
```


⚠️ **about Android SDK**  
- thistemplatecanwithin Operit  Ubuntu environmentmediumbuild
- completecompileneedwantinstall Android SDK
- recommendedusing Android Studio intocompleteon


Gradle willautofrom Google Maven download AAPT2，only x86_64 version，
in ARM64 environmentdownwillnone，for ARM64 version。

**download**（AndroidIDE ）：
- GitHub: https://github.com/AndroidIDEOfficial/platform-tools
- Release: https://github.com/AndroidIDEOfficial/platform-tools/releases/tag/v34.0.4
- ARM64 aapt2: https://github.com/AndroidIDEOfficial/platform-tools/releases/download/v34.0.4/aapt2-arm64-v8a

**step 1： SDK build-tools aapt2**
```bash
cd $ANDROID_SDK/build-tools/34.0.0/
wget -O aapt2 https://github.com/AndroidIDEOfficial/platform-tools/releases/download/v34.0.4/aapt2-arm64-v8a
chmod +x aapt2
./aapt2 version
```

**step 2： Gradle cachemedium aapt2**（mostoffkey）
```bash
cd ~/.gradle/caches/modules-2/files-2.1/com.android.tools.build/aapt2/8.6.0-11315950/<hash>/
cp $ANDROID_SDK/build-tools/34.0.0/aapt2 .
zip -f aapt2-8.6.0-11315950-linux.jar aapt2
```

**optional： transforms cachemedium aapt2**
```bash
find ~/.gradle/caches/transforms-4 -name "aapt2" -type f -exec cp $ANDROID_SDK/build-tools/34.0.0/aapt2 {} \;
```

**newcompile**
```bash
./gradlew clean assembleDebug --no-daemon
```

⚠️ **about**
- defaultfor `com.java.myapplication`
- releasefrontforyou

⚠️ **aboutsignature**  
- Debug versionautousingdebugsignature
- Release versionneedwantconfigurationsignaturekey


- [Jetpack Compose document](https://developer.android.com/jetpack/compose)
- [Material Design 3](https://m3.material.io/)
- [Android on](https://developer.android.com/)
- [Kotlin document](https://kotlinlang.org/)


- using `./gradlew --scan` canwithdetailedbuild
- using `./gradlew build --info` detailedbuildlog
- `gradle.properties` canwithbuildcan

Happy Coding! 🤖✨
