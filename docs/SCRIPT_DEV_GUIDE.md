
## 1. bio

documentinforonaboute.g.、buildandautoscriptall。**scriptinforlargetool，byimportto Operit AI canassistantmedium，by AI according touserinto，fromlargeextensionappfeatureedge。** scriptbased onlarge，used fordevice、UIauto、requestandfiletool。

scriptwantusing **TypeScript** ，withitslargetypesystem，alsocanwithusing JavaScript (ES6+)。


**📝 mostsimplesimple： JavaScript**

ifyouonlyyesfastscript，notconfigurationenvironment，canwithcreate `.js` file JavaScript code。notneedwantinstall TypeScript、notneedwantcompile，onlyneedwanttextediti.e.can。 **[ 4 ：script](#4-script-typescript)** mediumcodeend，typei.e.can。

**pairatneedwantmoreonverifyon，Itypedifferentonpath：**

* **path A：in Operit itemmediumon (recommended)**: yesmostsimplesimplefast，noneneedmanualconfigurationenvironment。wantfastscriptitemon。
* **path B：createindependentscriptitem (highlevel)**: ifyoucreateandscriptrepository，orwillscriptforindependentrelease，canwithselectthispath。needwantyoumanualdoneitem。

---


yesmostrecommended。Operit itemjustyesfeaturefinishonenvironment，letyouatmanualconfiguration。

**step 1: iteminstalldependent**

```bash
git clone https://github.com/AAswordman/Operit.git
cd Operit

npm install
```

**step 2: createyouscript**

scriptallin `examples/` directorydown。inthisdirectorymediumcreatenewfile，e.g. `my_first_script.ts`，thenwilldowncodecopyinto。

```typescript
/*
METADATA
{
    "name": "MyFirstScript",
"description": "Iscript，used for。",
    "category": "TUTORIAL",
    "tools": [
        {
            "name": "hello_world",
"description": "。",
            "parameters": [
                {
                    "name": "name",
"description": "want",
                    "type": "string",
                    "required": true
                }
            ]
        }
    ]
}
*/

// referencetype，willyoucodeautoall
/// <reference path="./types/index.d.ts" />

// yesscriptend，suggestedyoucomplex
const MyFirstScript = (function () {
// function，processsuccess/failedback
    async function wrap(func: (params: any) => Promise<any>, params: any) {
        try {
            const result = await func(params);
complete(result); // complete() endendscript
        } catch (error) {
complete({ success: false, message: `failed: ${error.message}` });
        }
    }

// yesyoutoolconcreteactuallynow
    async function hello_world(params: { name: string }): Promise<any> {
const message = `you, ${params.name}! to Operit script。`;
await Tools.System.sleep(500); // built-inAPI
        return { success: true, message: message };
    }

// exportyoutool，itscanwithby
    return {
        hello_world: (params: any) => wrap(hello_world, params),
    };
})();

// willtoolfunctionscript
exports.hello_world = MyFirstScript.hello_world;
```

**step 3: compilescript**

TypeScript (`.ts`) fileneedwantbycompiledone JavaScript (`.js`) onlycan。`tsc` commandwillauto `tsconfig.json` fileaccording toitsconfigurationcompile。

```bash
cd examples

npx tsc
```

successback，youwillto `my_first_script.ts` edgedone `my_first_script.js` file。

**step 4: indeviceupscript**

correctyouconnecteddeviceonUSBdebug。thenbackitemdirectory，usingItoolscript。

```bash
cd ..

# Windows:
tools\\execute_js.bat examples\\my_first_script.js hello_world "{\\"name\\":\\"\\"}"
# Linux / macOS:
./tools/execute_js.sh examples/my_first_script.js hello_world '{"name":""}'
```

**step 5: result**

scriptwillautostartdevicelog。if，youwillintoincluding `"you, !..."` successinformation。

**you！**

youalreadyviadonescriptonand。nowinyoualreadyvia，canwithcontinuedeep **[ 3 ：](#3-)** `METADATA` detailedconfigurationand `Tools` API more，orto **[ 6 ：UIautounderstand](#6-uiautounderstand)** morelargeautoscript。

---


ifyouindependentyouscript，canwithperwithdownstepfromstartonenvironment。


`package.json` fileyes Node.js itemclearsimple，used foritemdataanddependentitem。

**step 1: create `package.json`**

inyounullitemfilemedium，createfor `package.json` file，withdowncontent：

```json
{
    "name": "my-script-project",
    "version": "1.0.0",
    "description": "My new script project.",
    "scripts": {
        "build": "tsc"
    },
    "devDependencies": {
        "@types/node": "^22.0.0",
        "typescript": "^5.4.5"
    }
}
```
*note: Irecommendedusingnewversion `typescript` and `@types/node`，youcanwithaccording toneedwantversion。*

**step 2: installdependent**

open，initemdirectorydownwithdowncommandinstallondependent：

```bash
npm install
```

thiscommandwillaccording to `package.json` medium `devDependencies` download `typescript` and Node.js type。

#### 2.2. configuration TypeScript (`tsconfig.json`)

`tsconfig.json` fileused for TypeScript compileoptions，ite.g.will `.ts` filecompiledone `.js` file。

**step: create `tsconfig.json`**

initemdirectorycreate `tsconfig.json` file，copywithdownrecommendedconfiguration。configurationanditemusingconfiguration (`examples/tsconfig.json`) ，correct。

```json
{
  "compilerOptions": {
    "target": "es2017",
    "module": "commonjs",
    "lib": [
      "es2017",
      "dom"
    ],
    "declaration": false,
    "strict": false,
    "noImplicitAny": false,
    "strictNullChecks": true,
    "noImplicitThis": true,
    "alwaysStrict": false,
    "noUnusedLocals": false,
    "noUnusedParameters": false,
    "noImplicitReturns": true,
    "moduleResolution": "node",
    "allowSyntheticDefaultImports": true,
    "esModuleInterop": true,
    "experimentalDecorators": true,
    "emitDecoratorMetadata": true,
    "skipLibCheck": true,
    "forceConsistentCasingInFileNames": true,
    "typeRoots": [
      "./types"
    ]
  },
  "include": [
    "**/*.ts"
  ],
  "exclude": [
    "node_modules"
  ]
}
```

**offkeyconfigurationunderstand:**
-   `"target": "es2017"`: willcodecompilefor ES2017 version JavaScript。
- `"module": "commonjs"`: using CommonJS modulesystem，yesscriptenvironmentwant。
- `"typeRoots": ["./types"]`: typefile (`.d.ts`) directory。youneedwantmanualinitemmediumcreate `types` file，willtypefile (`index.d.ts`, `files.d.ts` etc.) into，onlycan `Tools` etc.globalobjectcan。
- `"include": ["**/*.ts"]`: compilecompilecurrentdirectorydown `.ts` file。

donewithupstepback，youitemjust。nowinyoucanwithcontinuebacksection，understanditemconcreteendandscriptmethod。


forletyouscriptcanand，canindeviceup，youneedwantfromoninitem（i.e. `assistance` item）mediumcopyfiletoyounewiteminside。

**needwantcopycontent：**

1. **typefile**: willitemmedium `examples/types/` filecopytoyounewitemdirectory，correctfilenamejustyes `types`。and `tsconfig.json` medium `"typeRoots": ["./types"]` configurationpair。file `Tools` etc.globalobjecttype，yescodecanoffkey。
2. **tool**: willitemdirectorydown `tools/` filecopytoyounewitemdirectory。script（e.g. `execute_js.bat`）yesindeviceupandtestyoucode。

**copybackitemend**

donewithupstepback，younewitemfilestartthisyes：

```plaintext
my-script-project/
├── node_modules/
├── tools/
│   ├── execute_js.bat
│   └── execute_js.sh
├── types/
│   ├── core.d.ts
│   ├── files.d.ts
│   ├── index.d.ts
│   ├── network.d.ts
│   ├── system.d.ts
│   ├── ui.d.ts
│ └── ... (othertypefile)
├── my_first_script.ts // yesyouwillcreatescriptfile
├── package.json
└── tsconfig.json
```

nowin，youonenvironmentalreadyviafinishalljust。


instartscriptbefore，understandwithdownimportant：


eachscriptfileonallincluding `/* METADATA ... */` block。blockscriptname、description、classwithandmostimportant——ittool。**blockdatayes Operit AI understandyoufeature。AI willparse `METADATA` mediuminformation，willitsforavailable“tool”nowlargemodel（LLM），fromactuallynowviacomplexcomplexscriptcapability。**

**：** (`examples/automatic_bilibili_assistant.ts`)

```typescript
/*
METADATA
{
    "name": "Automatic_bilibili_assistant",
"description": "highlevelBcanassistant，viaUIautoactuallynowBapp...",
    "category": "UI_AUTOMATION",
    "env": ["BILIBILI_SESSDATA"],
    "tools": [
        {
            "name": "search_video",
"description": "inBvideocontent",
            "parameters": [
                {
                    "name": "keyword",
"description": "offkey",
                    "type": "string",
                    "required": true
                },
                // ... more parameters
            ]
        },
        // ... more tools
    ]
}
*/
```

- `name`: scriptidentify。
-   `description`: pairscriptfeaturedetaileddescription。
- `category`: scriptclass，e.g. `UI_AUTOMATION`, `NETWORK`, `DAILY_LIFE`。
- `env`: （optional）stringarray，lightthisscript/whendependentenvironmentvariablesname，e.g.eachclass API Key。appwillaccording toinsideoutkeyin“environmentconfiguration”mediumpairinputitem，infrontverifyvariablesyesnoalreadyviaconfiguration。
- `tools`: array，thisscriptexternaltool（function）。
- `name`: toolfunction。
    -   `description`: toolfeaturedescription。
- `parameters`: toolparameterslist，eachparametersall `name`, `description`, `type`, and `required`。
- `advice`: （optional）“only/description”tool（e.g. usage_advice / workflow_guide）。
- `advice: true` when，thistoolnotwantinscriptmediumfunctionactuallynow。
- used for/description，whenwillskip“toolnotin”verify。


whenscriptindifferentdevicecapability/permissionetc.leveldownneedwantdifferenttool（ortoolneedwantdifferentdescription/parametersend）when，canwithin `METADATA` mediumusing `states` field。

`states` forarray，eachyes“state”（State）。systemwillaccording towhencapability（capabilities）pereach state `condition`，selectfor `true` state 。


- `id`: state ID（string），used forscriptidentifycurrentstate。
- `condition`: itemitem（string），using“class JS”。
- `inheritTools`: yesnolevel `tools`（value）。
- `excludeTools`: needwantfromtoolmediumtoollist（stringarray）。
- `tools`: this state outertoollist（ `tools` end）。ifandtool，its。


- `states` fornull：usinglevel `tools`。
- `states` non-null：fromuptodownfull `condition` state。
- notto：timetolevel `tools`。


- when `inheritTools=true`：withlevel `tools` for。
- app `excludeTools` deletetool。
- againwill state `tools` mergeinto（，differentnew）。


- ：`true` / `false` / `null`
- donetest：`in`（：`android.permission_level in ['ADMIN','ROOT']`）
- array：`[...]`

#### available capability key（built-in）

- `ui.virtual_display`: yesnocapability（boolean）
- `android.permission_level`: permissionetc.level（enum，willwithstringand）
-   `android.shizuku_available`: Shizuku yesnoavailable（boolean）
- `ui.shower_display`: Shower yesnoavailable（boolean）


whenwillscriptenvironmentglobalfunction `getState(): string`，backcurrent state `id`。


whenwillscriptenvironmentglobalfunction `getLang(): string`，backcurrentusingcode（e.g. `zh` / `en`）。unavailableback `en`。


in `METADATA` medium，withdowntextfieldallsupport“simplestring”or“manyobject”type：

- level：`description`
-   toollevel：`tools[].description`
-   parameterslevel：`tools[].parameters[].description`
- environmentvariables（usingobjectformat env light）：`env[].description`


1) **simple（string）**

```json
"description": "simpleshortdescription"
```

2) **/many（object）**

```json
"description": {
  "zh": "Chinesedescription",
  "en": "English description",
  "default": "Fallback description"
}
```


whenwillaccording tosystemselect，levellargefor：

- completetag（e.g. `zh-CN`、`en-US`，largesmall）
- againcode（e.g. `zh`、`en`）
- againtimeto `default`
- notto，timeforobjectmediumvalue


```typescript
/*
METADATA
{
  "name": "MyBilingualPackage",
  "description": {
"zh": "data",
    "en": "Bilingual metadata demo",
    "default": "Bilingual metadata demo"
  },
  "env": [
    {
      "name": "MY_API_KEY",
      "description": {
"zh": "used for API key",
        "en": "API key for accessing a service",
        "default": "API key"
      },
      "required": true
    }
  ],
  "tools": [
    {
      "name": "hello",
      "description": {
"zh": "",
        "en": "Say hello to someone",
        "default": "Say hello"
      },
      "parameters": [
        {
          "name": "name",
          "description": {
"zh": "want",
            "en": "Name to greet",
            "default": "Name"
          },
          "type": "string",
          "required": true
        }
      ]
    }
  ]
}
*/
```

### 3.3. usingbuilt-intool (Tools)

global `Tools` object，itincludingandlevelsystemAPI。APIbyclasstodifferentnullbetweendown:

- `Tools.System`: systemlevel，e.g. `sleep()`, `startApp()`, `stopApp()`。
- `Tools.UI`: UIauto，e.g. `getPageInfo()`, `pressKey()`, `swipe()`, `setText()`。
- `Tools.Files`: filesystem，e.g. `read()`, `write()`, `list()`。
- `Tools.Network`: request，e.g. `httpGet()`, `httpPost()`。
- `UINode`: used forandUIclass。

toolfunctionallyes**asynchronous**，whenusing `await`。

```typescript
// wait3
await Tools.System.sleep(3000);

// getcurrentinformation
const pageInfo = await Tools.UI.getPageInfo();

// inup
await Tools.UI.swipe(540, 1800, 540, 900);
```


recommendedusing TypeScript script，canwith `types/` directorymediumtype，moreonverify。


inyouselectscriptdirectorydowncreatenew `.ts` file，e.g. `my_new_script.ts`。


infileadd `METADATA` block，youscriptandtool。

```typescript
/*
METADATA
{
    "name": "MyNewScript",
"description": "used forscriptonnewscript。",
    "category": "TUTORIAL",
    "tools": [
        {
            "name": "hello_world",
"description": "。",
            "parameters": [
                {
                    "name": "name",
"description": "want",
                    "type": "string",
                    "required": true
                }
            ]
        }
    ]
}
*/
```


usingi.e.function (IIFE) script，globalscope。

```typescript
// referencetype，withcode
/// <reference path="./types/index.d.ts" />

const MyNewScript = (function () {
// function，used forbackresult
    async function wrapToolExecution(func: (params: any) => Promise<any>, params: any) {
        try {
            const result = await func(params);
            complete(result);
        } catch (error) {
console.error(`tool ${func.name} failed`, error);
            complete({
                success: false,
message: `toolwhenoutererror: ${error.message}`,
            });
        }
    }

    // actuallynow `hello_world` tool
    async function hello_world(params: { name: string }): Promise<any> {
        const { name } = params;
        
        // usingbuilt-intool
        await Tools.System.sleep(500);
        
const message = `you, ${name}! usingscript。`;
        
        // backsuccessresult
        return { success: true, message: message };
    }

    // exporttool
    return {
        hello_world: (params: any) => wrapToolExecution(hello_world, params),
    };
})();

// exportmodule，itscanwithbysystem
exports.hello_world = MyNewScript.hello_world;
```


- infileadd `/// <reference path="./types/index.d.ts" />` canwithlet TypeScript compileandyouIDE（e.g. VS Code）toglobaltype。
- `types/` directorydown `.d.ts` filedetailedavailabletoolsignatureandbacktype。e.g.，`types/system.d.ts` medium `Tools.System.sleep` parametersandbackvalue。


whenyouscriptback，mostjustyesnowcode。`examples/` directorydownincludingmanyfeatureeachscript，Iwithdownforrecommendedinto：


scriptyesfromstart、detailed。itnotonlyonlyyestool，moreyesdynamicondocument。

* ****: detailedunderstandvariables、datatype、`async/await` and `try/catch` errorprocess。
* **modeinto**: fromsimplesimpleglobalfunctionstart，stepforusing `IIFE` modescope，finalintotoIrecommended `Wrapper` mode，letyoudeepunderstandforIcodewant。
* **`Tools` API **: e.g. `Tools.System` and `Tools.Files` andsystem。
* **suggested**: ifyoupair TypeScript/JavaScript not，orpair `IIFE` and `Wrapper` modeto，completeiterationthisfile。


scriptactuallynowactuallymanytool，yesmost。

* **request**: e.g.using `Tools.Net.visit` getcontent。
* **manytool**: `combined_search` functione.g.intoolinternalothermanytool，using `Promise.all` concurrencyit，large。
* **codecomplex**: `performSearch` forinternalfunction，bymanyexporttoolcomplex，code。


yessimpletool，manytypewhenbetweenformatfeature。

* **IIFE **: finishe.g.using `IIFE` moderelated、nonefunction。
* **manyfunctionexport**: e.g.infilemediumexportmanysmallfeaturefunction。
* **noneexternaldependent**: scriptfinishallnotdependent `Tools` API，yes。


scriptstartverysimplesimple，ittypeandAIspecial。

* **description(Description)**: `output_image` tool `description` fieldsimplesimpledescriptionfeature，yesoutsegment(prompt)，AIe.g.viaoutputformatMarkdowntextimage。
* **classtool**: light `METADATA` notonlycanwithcanfunction，alsocanwithfortypeAI“”or“knowidentify”。

viawithupscript，youcanwithmorefastscriptonandmostactually。


UIautoyesmanyscript。

### `UINode` object

`Tools.UI.getPageInfo()` backendyes `UINode` objecttree。each `UINode` upUI，youcanwithviait：
- (`findById`, `findByText`, `findByClass`, `findAllBy...`)
- getproperty (`text`, `contentDesc`, `bounds`, `resourceId`)
- (`click()`)


yesautostep。

```typescript
// getcurrentnode
const page = await UINode.getCurrentPage();

// 1. viaID (most)
const searchBox = page.findById('com.example:id/search_box');

// 2. viatextcontent
const loginButton = page.findByText("login");

// 3. viaclass
const allTextViews = page.findAllByClass('TextView');

// 4. viacontentdescription (contentDescription)
const backButton = page.findByContentDesc("back");
```


toback，canwithpairitsinto。

```typescript
if (loginButton) {
    await loginButton.click();
await Tools.System.sleep(2000); // wait
}
```

## 7. debug

- using `console.log()`、`console.error()` etc.functionoutputlog。loginformationcanwithinenvironmentmedium。
- willcomplexcomplexdonesmallfunction，foreachfunctionaddclearlogoutput。
- inUIback，when `Tools.System.sleep()` waitUIupdate，throughfastfailed。

## 8. compile

TypeScript script (`.ts`) needwantbycompiledone JavaScript (`.js`)onlycanby。itemalreadyconfiguration `tsconfig.json`，throughcanwithusing `tsc` commandcompilescript。


whenyoufinishscriptwillitscompiledone JavaScript back，canwithusing `tools/` directorydownscriptvia ADB (Android Debug Bridge) indeviceupit。


- **Android SDK (ADB)**: correctyoualreadyviainstall Android SDK，and `adb` commandinyousystempathmediumavailable。
- **device**: on“USBdebug”featuredevice，alreadyauthorizeintodebug。
- **Operit appprogram**: correct `com.twent` appprogramalreadyviainstallindeviceup。scriptdependentatappinner `ScriptExecutionReceiver` andprocess ADB command。


`tools` directorydown `execute_js.bat` (Windows) and `execute_js.sh` (Linux/macOS) scriptsimplestream。

**usingmethod (with Windows for):**

opencommandtool，withdowncommand：

```cmd
tools\\execute_js.bat <JSfile path> <wantfunction> [JSONformatparameters]
```


falseIwant `my_new_script.js` medium `hello_world` function，parameters `{ "name": "" }`：

```cmd
tools\\execute_js.bat examples\\my_new_script.js hello_world "{\\"name\\":\\"\\"}"
```

- ifmanydevice，scriptwillyouselectwantdevice。
- note：in Windows `cmd` medium，JSON stringmediumneedwantusing `\` 。


scriptback，`console.log` outputwithand `complete()` functionbackresultwilltodevicelogmedium。youcanwithusing `adb logcat` information。

forthrough，scriptwillautostartlisten `JsEngine` taglog。

```bash
adb logcat -s JsEngine:*
```

youwillintosimilardownformatoutput，itsmediumincludingscriptresult：

```
I/JsEngine: Script execution completed.
Result: {"success":true,"message":"you, ! usingscript。"}
```

justdonefromtodeviceuptestcompleteon。


forintostepsimpleonstream，item VS Code startconfiguration，letyoucanwithineditinnerkeyandtestscript。

**e.g.using：**

1.  in VS Code mediumopenyouwanttestscriptfile（`.ts` or `.js`）。
2. to“anddebug”view (fastkey `Ctrl+Shift+D`)。
3. indownsimplemedium，youwilltoavailableconfiguration：
- **`inAndroiddeviceupTS (compile+)`**: **recommended**。whenyoucurrentlyedit `.ts` filewhen，selectthisitem。itwillautocompileyoucode，thenyouinputwantfunctionandparameters，finallyindeviceup。
- **`inAndroiddeviceupJS`**: used foralreadyviacompile `.js` file。streamandupsimilar，notwillcompilestep。
4. green“startdebug”per (F5)。
5. according toout，nextinput**function**and **JSON formatparameters**，thenpertime。

VS Code willautoopennew，script，youcanwithinthismediumto `adb logcat` actuallywhenoutput。donestreamlargeonanddebug。

## 10. VS Code configuration (optional)

forsafeanddifferentonenvironmentconflict，`.vscode` filethroughwillbyaddto `.gitignore` medium，itemalsonotouter。 `launch.json` and `tasks.json` config filenotwillbycommittoversionmedium。

ifyouusingupsectiondescription VS Code keystartfeature，youneedwantmanualinitemdirectorycreatefile。

### 10.1. create tasks.json

1. initemdirectorycreatefor `.vscode` file。
2. in `.vscode` fileinner，createfor `tasks.json` file。
3. willwithdowncontentcopypasteto `tasks.json` filemedium：

```json
{
    "version": "2.0.0",
    "tasks": [
        {
"label": "JavaScripttoAndroiddevice",
            "type": "shell",
            "command": ".\\tools\\execute_js.bat",
            "args": [
                "${fileDirname}\\${fileBasenameNoExtension}.js",
                "${input:jsFunction}",
                "${input:jsParameters}"
            ],
            "windows": {
                "command": ".\\tools\\execute_js.bat"
            },
            "linux": {
                "command": "./tools/execute_js.sh"
            },
            "osx": {
                "command": "./tools/execute_js.sh"
            },
            "problemMatcher": [],
            "group": {
                "kind": "build",
                "isDefault": true
            },
            "presentation": {
                "reveal": "always",
                "panel": "new",
                "focus": true
            }
        },
        {
            "label": "tsc-watch",
            "type": "shell",
            "command": "tsc",
            "args": [
                "--watch",
                "--project",
                "."
            ],
            "isBackground": true,
            "problemMatcher": "$tsc-watch",
            "group": "build",
            "presentation": {
                "reveal": "always",
                "panel": "dedicated",
                "focus": false
            }
        },
        {
"label": "TypeScripttoAndroiddevice",
            "dependsOn": [
                "tsc-watch"
            ],
            "dependsOrder": "sequence",
            "type": "shell",
            "command": ".\\tools\\execute_js.bat",
            "args": [
                "${fileDirname}\\${fileBasenameNoExtension}.js",
                "${input:jsFunction}",
                "${input:jsParameters}"
            ],
            "windows": {
                "command": ".\\tools\\execute_js.bat"
            },
            "linux": {
                "command": "./tools/execute_js.sh"
            },
            "osx": {
                "command": "./tools/execute_js.sh"
            },
            "problemMatcher": [],
            "group": "test",
            "presentation": {
                "reveal": "always",
                "panel": "new",
                "focus": true
            }
        }
    ],
    "inputs": [
        {
            "id": "jsFunction",
"description": "wantJavaScriptfunction",
            "default": "main",
            "type": "promptString"
        },
        {
            "id": "jsParameters",
            "description": "functionparameters(JSONformat)",
            "default": "{}",
            "type": "promptString"
        }
    ]
}
```

### 10.2. create launch.json

1. in `.vscode` fileinner，createfor `launch.json` file。
2. willwithdowncontentcopypasteto `launch.json` filemedium：

```json
{
    "version": "0.2.0",
    "configurations": [
        {
            "name": "Python Debugger: Current File",
            "type": "debugpy",
            "request": "launch",
            "program": "${file}",
            "console": "integratedTerminal"
        },
        {
"name": "inAndroiddeviceupJS",
            "type": "node",
            "request": "launch",
"preLaunchTask": "JavaScripttoAndroiddevice",
            "presentation": {
                "hidden": false,
                "group": "",
                "order": 1
            }
        },
        {
"name": "inAndroiddeviceupTS (compile+)",
            "type": "node",
            "request": "launch",
"preLaunchTask": "TypeScripttoAndroiddevice",
            "presentation": {
                "hidden": false,
                "group": "",
                "order": 2
            }
        }
    ]
}
```

donefilecreateback，restart VS Code，“anddebug”mediumconfigurationitemjustthisavailable。