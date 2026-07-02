
documentused fordescriptionitem“defaulttool（default tools）”，withandwhenyouwant**toolparameters/signature**when，needwantsynchronousfileand。

：only schema / JS / examples / docs，whentoolfailedorscripttypenot。

---


defaulttoollargee.g.down：

1. **tool Prompt / Schema**（toolpair LLM “description”）
2. **toolregister**（ toolName -> executor start）
3. **toolactuallynow**（Kotlin truecorrect）
4. **script（JS Tools）**（ JS/TS scriptmore API）
5. **andtype**（examples/types and examples/**）
6. **document**（docs/package_dev etc.）
7. ** / **（app/src/main/assets/packages/*.js etc.）

itsmedium (1)(4)(5)(6) yes“pairouter”，(2)(3) yes“actuallynow”。

---


downper“//optionalverify”。


- **file**：`app/src/main/java/com/ai/assistance/operit/core/config/SystemToolPrompts.kt`
- **youwant**：
- pairtool `parametersStructured`（new/delete//required）
- update `description` / `details`（itsyes、、parametersunderstand）
- ifmediumdescription，placeallsynchronous

for：
- yes LLM done tool call according，notwill LLM continueperoldparameters。



- **file**：`app/src/main/java/com/ai/assistance/operit/core/tools/ToolRegistration.kt`
- **youwant**：
- confirmtoolnotwhen，noneneedregister，wantconfirmto executor
- tool/more，needwantsynchronousregisteritem

for：
- toolortoolwhen，ifregistersynchronous，willoutnow“toolnotin/none”。



- **directory**：
  - `app/src/main/java/com/ai/assistance/operit/core/tools/defaultTool/standard/*`
  - `app/src/main/java/com/ai/assistance/operit/core/tools/defaultTool/debugger/*`
  - `app/src/main/java/com/ai/assistance/operit/core/tools/defaultTool/admin/*`
  - `app/src/main/java/com/ai/assistance/operit/core/tools/defaultTool/root/*`
  - `app/src/main/java/com/ai/assistance/operit/core/tools/defaultTool/accessbility/*`
- `app/src/main/java/com/ai/assistance/operit/core/tools/defaultTool/ToolGetter.kt`（perpermissionlevelselectconcreteactuallynow）
- **youwant**：
- willoldparametersfornewparameters（`tool.parameters.find { it.name == "..." }`）
- iftoolin `debugger/root/admin/accessibility` directorydown override / actuallynow：actuallynowinsidewantsynchronousupdateparametersandverify
- newparametersverify：required、、defaultvalue、strategy
- updateerrormessage（wantcancorrect）

for：
- notinsidejust schema ，levelalsonottoparametersorfornotpair。



- **file**：`app/src/main/java/com/ai/assistance/operit/core/tools/javascript/JsTools.kt`
- **youwant**：
- updatepair JS wrapper functionsignature
- update wrapper internal `params` objectfield
- note `undefined/null` process（JS issue）

for：
- manyscriptyes `Tools.Files.xxx` notyes toolCall。



- **file**：`examples/types/*.d.ts`（itsyes `examples/types/files.d.ts`、`examples/types/chat.d.ts`、`examples/types/core.d.ts` etc.）
- **youwant**：
  - updatefunctionsignatureandparameterstype
- ifnew/type（e.g. `"replace" | "delete" | "create"`）， type
- confirmbacktypeandfieldcorrect

for：
- yesscript TS whentype。



- **directory**：`examples/**`
- **youwant**：
- updateinsidepair `Tools.*` parameters（through `*.ts` ）
- ifrepositoryinsidein `*.ts -> *.js` compile：onlyneedwant TS newbuild，notsuggestedmanual `*.js`
- itemin“compileback JS /backsimplefile”，needwantcorrectnewbuildbackalsobyupdate（downsection）

for：
- yesactually，willerrorusing；simultaneouslyalsocancanbyinto app。

description（advice-only tool）：
- toolonlyused fordescription/（e.g. `usage_advice`），in examples metadata inside `advice: true`。
- for `advice: true` toolnotwantinwhenintrueactuallyactuallynow，canskip“toolnotin”verify。



  - `app/src/main/assets/packages/*.js`
- `examples/*.js`（cancanyesbuildor bundle）

youwant：
- iffileyesbybuildscriptdone：this**newbuild**doneit（）
- ifcurrentrepositoryyescommit：justneedwantmanualsynchronousmediumsignature

description（packages synchronous）：

- `examples/*.ts` throughforscript**code**
- `examples/*.js` for**compile/**（notsuggested）
- `app/src/main/assets/packages/*.js` for App whenfile
- repository `sync_example_packages.py`：willper `packages_whitelist.txt` will `examples/*.js` copyto `app/src/main/assets/packages/*.js`

becausethis：

- scriptfeaturewhen， `examples/<package>.ts`，thenviabuild/compiledonepair `examples/<package>.js`
- finallyagain `sync_example_packages.py` synchronousto `assets/packages/`
- **notsuggestedmanual** `examples/*.js` or `assets/packages/*.js`（bybackbuildordone/not）

for：
- App actuallywhencancan assets inside JS ；youonly TS not assets，willoldparameters。



  - `docs/package_dev/*.md`
  - `docs/*.md`
- **youwant**：
- update API description、parametersdescription、
- update“offkey/noteitem”

for：
- documentyespairouterdescription；verymanyissueitsactuallydocumentandactuallynownot。

---


whenyouparameters `content` for `old/new/type` when，suggested（perneedoffkey）：

- `"apply_file"`（tool）
- oldparameters `"content"`（confirmin toolCall、schema、、assets）
- newparameters `"old"` / `"new"` / `"type"`（confirmusingcomplete）

note：ifyouin Kotlin/TS/JS alltoolinterface，allwillnot。

---



- `:app:compileDebugKotlin`（oretc.task）
- ： `JsTools.kt`、`ToolRegistration.kt`、`Standard*Tools.kt` signature/referenceerror


- if examples TypeScript buildstream：nextbuild（e.g. `npm run build` orrepositoryinner build script）
- if assets bybuilddone：newdone assets

---


- **onlylevel prompt**：LLM peroldparameters
- **only prompt JS wrapper**：scriptperoldparameters `params`
- **only TS， assets inside bundle**：App old bundle
- **parameterserrorupdate**：usernotknowcorrect，complexwrong

---


newtoolwhenthroughneedwant：

- `SystemToolPrompts.kt`：new ToolPrompt
- `ToolRegistration.kt`：register
- `Standard*Tools.kt`：actuallynow
- `JsTools.kt`：script（e.g.needwant）
- `examples/types/*.d.ts`：type（e.g.needwant）
- `docs/`：document

