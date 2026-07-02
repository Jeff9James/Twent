
detailedintroductionin Linux environmentdown（recommended Ubuntu/Debian）compile Android item **Operit** needallenvironmentconfigurationandstep。

## **about Operit**

**Operit AI** yesfeaturefinish AI canassistantapp，it**finishallindependent**at Android deviceup，large**toolcapability**。iteminforoncandeepandextension AI assistant。

instartcompilebefore，correctalreadyunderstanditemfeatureand。moreinformationitem [README.md](../README.md)。

## **directory**

1. step：installsystemdependent
2. step：install Android commandtool
3. step：configurationenvironmentvariables
4. step：install Android SDK and NDK
5. ：can - configurationcompile
6. step：compileitem
7. issue


first，Ineedwantupdatemanagerinstallcompileneedoffkeyitem：**Git** and **JDK 17**。
```bash 
sudo apt update

sudo apt install -y git wget unzip openjdk-17-jdk

installdoneback，verify Java versionyesnocorrect：
java -version  
``` 
**note：** itemwant **JDK 17**。forcorrectmostlarge，suggestedinstallandusing JDK 17。


for SDK，Iwillusingmore Android commandtool（Command Line Tools），large Android Studio。

1. **create Android SDK directory:**  
```bash
mkdir -p ~/Android/cmdline-tools
```
2. downloadcommandtool:
Android Developers ，copylatest Linux versionlink。
**warning：** downlinkonlyfor，checkforlatestlink！
```bash
wget https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -O ~/cmdline-tools.zip
```

3. decompressconfigurationdirectoryend:
commandtoolwantitsfileatfor latest directorymedium，else sdkmanager cancannoneidentify。
```bash
unzip ~/cmdline-tools.zip -d ~/Android/cmdline-tools

mv ~/Android/cmdline-tools/cmdline-tools ~/Android/cmdline-tools/latest

rm ~/cmdline-tools.zip
```
finaltoolpathfor ~/Android/cmdline-tools/latest/bin。


configurationenvironmentvariableswithsystemcanto **Java** and **Android SDK** relatedcommand，e.g. java、git and sdkmanager。

1. **editconfig file：**  
```bash
nano ~/.bashrc
```

2. **infileaddwithdowncontent：**
```bash
# =============== Java JDK 17 configuration ===============  
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64  
export PATH=$JAVA_HOME/bin:$PATH

# =============== Android SDK configuration ===============  
export ANDROID_HOME=$HOME/Android  
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$PATH  
export PATH=$ANDROID_HOME/platform-tools:$PATH
```

3. **configuration:**
```bash
source ~/.bashrc
```


usingonlyconfiguration sdkmanager commandinstallitemneed SDK 、buildtoolandversion NDK。

1. SDK can (offkeystep！):
thisstepyes，else Gradle buildwillbecausecanissuefailed。
```bash
yes | sdkmanager --licenses
```

2. installtool、SDK andbuildtool:
Operit itemdependentat android-34 and 34.0.0 buildtool。
```bash
sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
```
3. installitem NDK version:
itemwantusing NDK 25.1.8937393。
```bash
sdkmanager "ndk;25.1.8937393"
```


pairatconfigurationhigh（e.g. 16GB memoryorwithup），canwithvia Gradle configurationfastcompile。
initemdirectorydown **gradle.properties** filemedium，canwithwithdownparameters：

```properties
org.gradle.jvmargs=-Xmx8g -XX:MaxMetaspaceSize=1g -XX:+HeapDumpOnOutOfMemoryError

org.gradle.parallel=true

# org.gradle.workers.max=8
``` 


forapp GitHub relatedfeature（e.g.login、MCP ）cannormal，youneedwantregister GitHub OAuth Application configuration Client ID。

1. **create GitHub OAuth App:**  
- you GitHub onsettings：[**GitHub Developer Settings**](https://github.com/settings/developers)
- **"New OAuth App"**。
- withdowninformation：
- **Application name**: `Operit Dev` (oryou)
     - **Homepage URL**: `https://github.com/<you GitHub username>/Operit` (usingyou Fork backrepositoryaddress)
- **Authorization callback URL**: `operit://github-oauth-callback` (**finishall！**)

2. **get Client ID:**  
createsuccessback，willshowdone **Client ID**。copy ID。

3. **configurationitem:**
- initemdirectory，to `local.properties.example` file。
- copythisfilefor `local.properties`。
- open `local.properties` file，will `"YOUR_OWN_GITHUB_CLIENT_ID_HERE"` foryoucopy Client ID。

   ```properties
   GITHUB_CLIENT_ID=iv1.1234567890abcdef
   ```
**note：** `local.properties` filealreadyby Git ignore，becausethisyou ID notwillbycommittorepositorymedium，correctsafe。


environmentjust，nowinstartcompileitem。

1. itemrepositoryintodirectory:
according toneedwantselectwithdowntype（itemincluding Git module）：

**recommended： Fork backyourepository**
in GitHub openuprepository Fork： [AAswordman/Operit](https://github.com/AAswordman/Operit)
you Fork（noteusing --recurse-submodules）：
```bash
git clone --recurse-submodules https://github.com/<you GitHub username>/Operit.git
cd Operit
```  
（optional）adduprepositorywithsynchronousupdate：
```bash
git remote add upstream https://github.com/AAswordman/Operit.git
```  

**：not Fork，uprepository（only）**
```bash
git clone --recurse-submodules https://github.com/AAswordman/Operit.git
cd Operit
```  

ifyoualready --recurse-submodules，caninrepositorydirectorymedium：
```bash
git submodule update --init --recursive
```  
2. **downloaddependent (offkeystep！):**
`README.md` mediumto，itemdependentneedwantmanualdownload。from [ Google Drive link](https://drive.google.com/drive/folders/1g-Q_i7cf6Ua4KX9ZM6V282EEZvTVVfF7?usp=sharing) downloadfile，willitdecompressortoitemdirectorydownpair `libs` or `.keep` filefilemedium。 **warning：** ifskipthisstep，compilewillbecausemissingmissingdependentfailed。downloadtocompressdecompressfilejustcanwith。
```bash
./app/src/main/assets/models/.keep  
./app/src/main/assets/subpack/.keep  
./app/src/main/jniLibs/.keep
```

3. **toyoubranch (ifneedwant):**
```bash
git checkout docs/add-building-guide
```

4. **for Gradle addcanpermission:**
```bash
chmod +x ./gradlew
```

4. assembleDebug commandintocompile:
nextcompilewilldownloadlargedependent，wait。
```bash
./gradlew assembleDebug
```
5. APK file:
compilesuccessback，done APK fileatitemdirectorydownwithdownpath：
app/build/outputs/apk/debug/app-debug.apk


| errorinformation | resolve |
| :---- | :---- |
| sdkmanager: command not found | environmentvariablesnotcorrectsettingsor。check **~/.bashrc** filecontent， source ~/.bashrc。 |
| Could not determine Java version... | **JAVA_HOME** environmentvariablesincorrect，orinstallerror JDK version。correctinstalled **JDK 17** correctpath。 |
| NDK not found. | correctalreadyin **step** mediumusing sdkmanager installitemneed **ndk;25.1.8937393** version。 |
| You have not accepted the license agreements... | youskipornotsuccesscanstep。back **step** `yes |

