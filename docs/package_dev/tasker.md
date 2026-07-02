# API document: `tasker.d.ts`

documentdetailedintroduction `tasker.d.ts` filemedium API，this API and [Tasker](https://tasker.joaoapps.com/) autoappdonefeature。


Tasker donerelatedfeatureallinglobal `Tools.Tasker` nullbetweendown。moduleyoufromscriptmedium Tasker sendevent，actuallynowappautostream。

Tasker yes Android upfeaturelargeautotool，via API，youcanwith：
- from AI assistanttrigger Tasker task
- parameters Tasker config file（Profile）
- actuallynowcomplexcomplexappauto

---


### `triggerEvent(params: TriggerTaskerEventParams): Promise<string>`

Tasker sendevent，triggerpairtaskorconfig file。

- **`params`**: includingeventtypeandoptionalparametersobject。
- `task_type: string`: **()** eventtypeidentify。valuethisandyouin Tasker mediumconfigurationeventnamefinishall。
- `arg1?: string`: **optional**。stringparameters，canwithin Tasker mediumvia `%arg1` variables。
- `arg2?: string`: **optional**。stringparameters，canwithin Tasker mediumvia `%arg2` variables。
- `arg3?: string`: **optional**。stringparameters，canwithin Tasker mediumvia `%arg3` variables。
- `arg4?: string`: **optional**。stringparameters，canwithin Tasker mediumvia `%arg4` variables。
- `arg5?: string`: **optional**。stringparameters，canwithin Tasker mediumvia `%arg5` variables。
- `args_json?: string`: **optional**。JSON formatstring，used forcomplexcomplexdataend。when5simplesimpleparametersnot，orneedwantobject、arrayetc.complexcomplexdatawhenusing。

- **backvalue**: `Promise`，successwhenparseforlevelstatemessagestring。

---



trigger Tasker mediumtask，notneedwantouterparameters。

**Tasker configuration:**
- create Profile，Event typeselect "Intent Received"
- Action settingsforlistencustom
- orusing Tasker plugininterface

```typescript
async function triggerSimpleTask() {
    try {
        const result = await Tools.Tasker.triggerEvent({
            task_type: "MorningRoutine"
        });
        
        console.log(`Tasker response: ${result}`);
complete({ success: true, message: "successtriggerbetweentask。" });
    } catch (error) {
        complete({ success: false, message: `triggerfailed: ${error.message}` });
    }
}
```


Tasker simplesimplestringparameters，let Tasker according toparametersdifferent。

**Tasker configuration:**
- in Task mediumusing `%arg1`, `%arg2` etc.variables
- e.g.: shownotifywhenusing `%arg1` fortitle，`%arg2` forcontent

```typescript
async function sendNotificationViaTasker() {
const title = "willreminder";
const message = "willwillin15backstart";
    const priority = "high";

    try {
        await Tools.Tasker.triggerEvent({
            task_type: "ShowNotification",
            arg1: title,
            arg2: message,
            arg3: priority
        });

complete({ success: true, message: "notifyeventalreadysend Tasker。" });
    } catch (error) {
        complete({ success: false, message: `sendfailed: ${error.message}` });
    }
}
```


whenneedwantarray、objectorthrough5parameterswhen，using `args_json` field。

**Tasker configuration:**
- in Task mediumusing JavaScript or JavaScriptlet parse JSON
- `args_json` variables `JSON.parse()` parse

```typescript
async function triggerComplexTask() {
    const taskData = {
        action: "process_data",
        timestamp: Date.now(),
        items: [
            { id: 1, name: "taskA", priority: "high" },
            { id: 2, name: "taskB", priority: "medium" }
        ],
        config: {
            retry: true,
            timeout: 30000,
            notification: true
        }
    };

    try {
        await Tools.Tasker.triggerEvent({
            task_type: "DataProcessor",
            args_json: JSON.stringify(taskData)
        });

        complete({ 
            success: true, 
message: "complexcomplexdataalreadysend Tasker process。"
        });
    } catch (error) {
        complete({ 
            success: false, 
            message: `processfailed: ${error.message}` 
        });
    }
}
```


youcanwithsimultaneouslyusing `arg1-arg5` and `args_json`，e.g.simplesimpleparametersidentifytasktype， JSON detaileddata。

```typescript
async function hybridParameters() {
    try {
        await Tools.Tasker.triggerEvent({
            task_type: "SmartHomeControl",
arg1: "bedroom", // between
            arg2: "light",          // devicetype
arg3: "on", //
            args_json: JSON.stringify({
                brightness: 80,
                color: "#FF5733",
                transition_time: 2000,
                schedule: {
                    start: "18:00",
                    end: "22:00"
                }
            })
        });

complete({ success: true, message: "canalreadysend。" });
    } catch (error) {
        complete({ success: false, message: `sendfailed: ${error.message}` });
    }
}
```

---



manytypein Tasker mediumfrom API sendevent：

#### method 1: using Intent Received Event (recommended)

1. in Tasker mediumcreatenew Profile
2. select Event → System → Intent Received
3. settings Action foryouappsendcustom Intent action
4. in Task mediumusing `%arg1` to `%arg5` parameters

#### method 2: using Tasker plugininterface

ifyouappactuallynow Tasker plugininterface，canwithevent。


usingsystem，Tasker listen action。


**simplesimpleparameters:**
```
// in Tasker Task medium
Variable Set: %notification_title to %arg1
Variable Set: %notification_body to %arg2
Flash: %notification_title - %notification_body
```

**JSON parameters:**
```
// in Tasker Task mediumusing JavaScriptlet
Variable Set: %json_data to %args_json

// JavaScriptlet Action:
var data = JSON.parse(args_json);
var items = data.items;
var config = data.config;

// processdata...
setLocal("result", "processdone");
```

---


1. **event**: usingclear、description `task_type` name，suggestedusing PascalCase or snake_case 。

2. **parametersverify**: in Tasker addparametersverify，correcttodata。

3. **errorprocess**: startusing try-catch `triggerEvent` ，processcancanfailed。

4. **JSON format**: using `JSON.stringify()` correctyesvalid JSON string。

5. **test**: in Tasker mediummanualtest Task，confirmcorrectbackagainvia API trigger。

6. **document**: foreach `task_type` document，descriptionneedwantparametersanditsformat。

---


**issue: Tasker responseevent**
- check Tasker Profile yesnoenabled
- confirm `task_type` and Tasker mediumconfigurationfinishall（largesmall）
- check Tasker log (Run Log) yesnotoevent

**issue: parametersin Tasker mediumfornull**
- confirminsendwhenparametersvaluenotfor `undefined` or `null`
- check Tasker mediumvariablesyesnocorrect (`%arg1` `arg1`)

**issue: JSON parsefailed**
- using `JSON.stringify()` string
- correctobjectnotincludingreference
- in Tasker mediumadd try-catch process JSON parseerror

