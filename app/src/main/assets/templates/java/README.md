
yesusing Gradle build Java itemtemplate。


```
operit-java-project/
├── build.gradle.kts          # Gradle buildconfiguration
├── settings.gradle.kts # Gradle itemconfiguration
├── src/
│   ├── main/
│   │   ├── java/
│   │   │   └── com/operit/app/
│ │ │ ├── Main.java # program
│ │ │ └── Calculator.java # class
│   │   └── resources/
│   │       └── application.properties  # config file
│   └── test/
│       └── java/
│           └── com/operit/app/
│ └── CalculatorTest.java # simpletest
└── .gitignore                # Git ignorefile
```

## faststart

front ** → environmentconfiguration**，installwithdowntool：
- ✅ OpenJDK 17
- ✅ Gradle

1. **"🔧 initialize Gradle Wrapper"** per
- willdone `gradlew` and `gradle/` directory
- nextwillautodownload Gradle 8.5

- **builditem**: "🔨 builditem"
- **program**: "▶️ program"
- **test**: "🧪 test"
- ** JAR**: "📦 JAR"
- **cleanupbuild**: "🧹 cleanupbuild"

### manualcommand
```bash
# using Gradle Wrapper（recommended）
./gradlew build
./gradlew run
./gradlew test

gradle build
gradle run
```

```bash
./gradlew jar
java -jar build/libs/operit-java-project-1.0.0.jar
```

## featurefeature

✅ ** Gradle itemend**
✅ **Java 17** support  
✅ **JUnit 5** simpletest
✅ **** - Maven Central + inside
✅ **Fat JAR** - includingdependentcan JAR

## adddependent

in `build.gradle.kts` mediumadddependent：

```kotlin
dependencies {
    implementation("com.google.guava:guava:32.1.2-jre")
    implementation("com.google.code.gson:gson:2.10.1")
}
```

## customconfiguration

- `build.gradle.kts` morebuildconfiguration
- in `src/main/java` mediumaddnew Java class
- in `src/test/java` mediumaddsimpletest
- edit `.operit/config.json` custom Operit command

Happy Coding! ☕
