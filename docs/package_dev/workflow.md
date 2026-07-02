# API document: `workflow.d.ts`

documentdetailedintroduction `workflow.d.ts` filemedium API，this API largestream（Workflow）feature，youcreate、andautostream。


streamrelatedfeatureallinglobal `Tools.Workflow` nullbetweendown。streamyestypecanautotool，bynode（Nodes）and（Connections）done，canwithactuallynowcomplexcomplexautotask。

- **stream (Workflow)**: completeautostream，includingmanynodeanditbetween。
- **node (Node)**: streammediumsimple，fortriggernode（Trigger）andnode（Execute）。
- **triggernode (Trigger Node)**: streamwhenstart，e.g.scheduledtrigger、eventtriggeretc.。
- **node (Execute Node)**: wantconcrete，e.g.sendnotify、 API、fileetc.。
- ** (Connection)**: nodebetweenanddatastream。

---


### nodetype

triggernodeyesstream，streamstartitemitem。

**triggertype:**
- **scheduledtrigger**: inscheduledbetweenorperbetween
- **eventtrigger**: whensystemeventwhen
-   **manualtrigger**: via API or UI manualstart
- **itemitemtrigger**: whenitemitemfullwhen

nodestreammediumwantconcrete。

**type:**
- **tool**: systemtool（Files, Net, System etc.）
- **itemitem**: according toitemitembranch
- ****: repeat
-   **dataconvert**: processandconvertdata

nodebetweenoffandstream，including：
- fromnodestart (`from`)
- tonodeendend (`to`)
- optionalitemitem
- data

---


### `create(params: CreateParams): Promise<Info>`

createnewstream。

- **`params`**: streamcreateparametersobject
- `name: string`: **()** streamname，used foridentifyandshow。
- `description?: string`: **optional**。streamdetaileddescription，descriptionitsandfeature。
- `nodes?: Node[] | string`: **optional**。nodearrayor JSON string。ifnot，willcreatenullstream。
- `connections?: Connection[] | string`: **optional**。arrayor JSON string。nodebetweenstream。
- `enabled?: boolean`: **optional** (defaults to `true`)。streamyesnoenable。disablestreamnotwillbytriggerstart。

- **backvalue**: `Promise`，successwhenparseforincludingstreaminformation `Info` object，includingstream ID、name、createwhenbetweenetc.。

### `get(params: GetParams): Promise<Detail>`

getstreamcompletedetailedinformation。

- **`params`**: parametersobject
- `workflow_id: string`: **()** wantstreamidentify。

- **backvalue**: `Promise`，successwhenparseforincludingstreamcompleteinformation `Detail` object，includingnode、andconfiguration。

### `update(params: UpdateParams): Promise<Info>`

updatenowstreamconfiguration。

-   **`params`**: updateparametersobject
- `workflow_id: string`: **()** wantupdatestream ID。
- `name?: string`: **optional**。newstreamname。
- `description?: string`: **optional**。newstreamdescription。
- `nodes?: Node[] | string`: **optional**。updatebacknodeconfiguration。willfinishallnownode。
- `connections?: Connection[] | string`: **optional**。updatebackconfiguration。willfinishallnow。
- `enabled?: boolean`: **optional**。enableordisablestream。

- **backvalue**: `Promise`，successwhenparseforupdatebackstreaminformation。

### `deleteWorkflow(params: DeleteParams): Promise<string>`

permanentdeletestream。

-   **`params`**: deleteparametersobject
- `workflow_id: string`: **()** wantdeletestream ID。

- **backvalue**: `Promise`，successwhenparseforconfirmdeletemessagestring。

**note**: thisnotcan，deletebackstreamdatawillpermanent。

### `list(): Promise<List>`

outalreadycreatestream。

- **backvalue**: `Promise`，successwhenparseforincludingstreaminformationarray。

### `trigger(params: TriggerParams): Promise<string>`

manualtriggerstream。

-   **`params`**: triggerparametersobject
- `workflow_id: string`: **()** wanttriggerstream ID。

- **backvalue**: `Promise`，successwhenparseforresultmessage。

---



createdailyearlyup8sendnotifystream。

```typescript
async function createMorningNotificationWorkflow() {
    try {
        const workflow = await Tools.Workflow.create({
name: "betweennotify",
description: "dailyearlyup8senditemnotify",
            nodes: [
                {
                    id: "trigger_1",
                    type: "trigger",
name: "scheduledtrigger",
                    config: {
                        trigger_type: "time",
                        time: "08:00",
                        repeat: "daily"
                    },
                    position: { x: 100, y: 100 }
                },
                {
                    id: "action_1",
                    type: "execute",
                    name: "sendnotify",
                    config: {
                        tool: "notification",
title: "early！",
message: "newstart，！"
                    },
                    position: { x: 300, y: 100 }
                }
            ],
            connections: [
                {
                    from: "trigger_1",
                    to: "action_1"
                }
            ],
            enabled: true
        });

console.log(`streamcreatesuccess，ID: ${workflow.id}`);
        complete({ 
            success: true, 
message: "betweennotifystreamalreadycreate",
            workflow_id: workflow.id 
        });
    } catch (error) {
        complete({ 
            success: false, 
            message: `createfailed: ${error.message}` 
        });
    }
}
```


createaccording tosenddifferentreminderstream。

```typescript
async function createWeatherBasedWorkflow() {
    try {
        const workflow = await Tools.Workflow.create({
name: "reminder",
description: "according tosendreminder",
            nodes: [
                {
                    id: "trigger_1",
                    type: "trigger",
                    name: "eachdaytrigger",
                    config: {
                        trigger_type: "time",
                        time: "07:00"
                    },
                    position: { x: 100, y: 200 }
                },
                {
                    id: "fetch_weather",
                    type: "execute",
name: "get",
                    config: {
                        tool: "http_get",
                        url: "https://api.weather.com/v1/current"
                    },
                    position: { x: 300, y: 200 }
                },
                {
                    id: "condition_check",
                    type: "execute",
name: "",
                    config: {
                        tool: "condition",
                        expression: "weather.rain > 0"
                    },
                    position: { x: 500, y: 200 }
                },
                {
                    id: "rainy_notify",
                    type: "execute",
name: "downreminder",
                    config: {
                        tool: "notification",
title: "",
message: "，out！"
                    },
                    position: { x: 700, y: 100 }
                },
                {
                    id: "sunny_notify",
                    type: "execute",
name: "reminder",
                    config: {
                        tool: "notification",
title: "good",
message: "very，out！"
                    },
                    position: { x: 700, y: 300 }
                }
            ],
            connections: [
                { from: "trigger_1", to: "fetch_weather" },
                { from: "fetch_weather", to: "condition_check" },
                { 
                    from: "condition_check", 
                    to: "rainy_notify",
                    condition: "true"
                },
                { 
                    from: "condition_check", 
                    to: "sunny_notify",
                    condition: "false"
                }
            ],
            enabled: true
        });

        complete({ 
            success: true, 
message: "reminderstreamalreadycreate",
            workflow_id: workflow.id 
        });
    } catch (error) {
        complete({ 
            success: false, 
            message: `createfailed: ${error.message}` 
        });
    }
}
```


getstreamupdateitsconfiguration。

```typescript
async function updateWorkflowExample() {
    const workflowId = "workflow_12345";

    try {
// getcurrentstream
        const details = await Tools.Workflow.get({
            workflow_id: workflowId
        });

console.log(`currentstreamname: ${details.name}`);
console.log(`node: ${details.nodes.length}`);
console.log(`: ${details.connections.length}`);

// updatestream（e.g.whendisable）
        await Tools.Workflow.update({
            workflow_id: workflowId,
            enabled: false,
description: "whendisable - medium"
        });

console.log("streamalreadyupdatedisable");
complete({ success: true, message: "streamupdatesuccess" });
    } catch (error) {
        complete({ 
            success: false, 
message: `failed: ${error.message}`
        });
    }
}
```


outsystemmediumstreamshowitsstate。

```typescript
async function listAllWorkflows() {
    try {
        const workflows = await Tools.Workflow.list();

console.log(` ${workflows.length} stream:`);

        workflows.forEach((wf, index) => {
            console.log(`${index + 1}. ${wf.name}`);
            console.log(`   ID: ${wf.id}`);
            console.log(`   state: ${wf.enabled ? 'enable' : 'disable'}`);
            console.log(`   description: ${wf.description || 'none'}`);
            console.log(`   createwhenbetween: ${wf.createdAt}`);
            console.log('---');
        });

        complete({ 
            success: true, 
            data: workflows,
message: `to ${workflows.length} stream`
        });
    } catch (error) {
        complete({ 
            success: false, 
message: `failed: ${error.message}`
        });
    }
}
```


manualstream（throughtriggeritemitem）。

```typescript
async function manualTriggerWorkflow() {
    const workflowId = "workflow_12345";

    try {
console.log("currentlymanualtriggerstream...");
        
        const result = await Tools.Workflow.trigger({
            workflow_id: workflowId
        });

console.log(`result: ${result}`);
        complete({ 
            success: true, 
message: "streamalreadysuccess",
            result: result 
        });
    } catch (error) {
        complete({ 
            success: false, 
            message: `triggerfailed: ${error.message}` 
        });
    }
}
```


deletenotagainneedwantstream。

```typescript
async function deleteWorkflowExample() {
    const workflowId = "workflow_12345";

    try {
// confirmstreamin
        const details = await Tools.Workflow.get({
            workflow_id: workflowId
        });

console.log(`deletestream: ${details.name}`);

// delete
        const result = await Tools.Workflow.deleteWorkflow({
            workflow_id: workflowId
        });

        console.log(result);
        complete({ 
            success: true, 
message: "streamalreadydelete"
        });
    } catch (error) {
        complete({ 
            success: false, 
            message: `deletefailed: ${error.message}` 
        });
    }
}
```

---


- usingdescriptionnodename，clearcleardescriptionnodefeature
- triggernodesuggestedwith "trigger_" on
- nodesuggestedwithfeature，e.g. "fetch_data", "send_notification"

- willrelatednodeinupinstart
- usingclear position ，up
- complexcomplexstreamusingstreamfeature（ifsupport）

### 3. errorprocess
-   foroffkeynodeadderrorprocessbranch
- usingitemitemnodecheckpreviousresult
- addretryandfailednotify

- instreammediumusingthroughlong sleep
- using（ifmanynodenonedependentoff）
- cleanupnotagainusingstream

- createsimplesimpleteststreamverify
- using `trigger()` methodmanualteststream
- log，understandeachnode
- inenvironmentenablefront，testeachtypeedge

- inupdatestreamfront，currentconfiguration（using `get()` get）
- largeupdatewhencreatenewstreamupdatenowstream
- forstreamaddversionindescriptionmedium，e.g. "v1.2 - adderrorretry"

- in `description` fieldmediumdetaileddescriptionstream
- eachnodeconfigurationparametersand
- descriptionnodebetweendatastreamanddependentoff

---



**scheduledtrigger:**
```typescript
{
    id: "trigger_1",
    type: "trigger",
name: "scheduledtrigger",
    config: {
        trigger_type: "time",
        time: "09:00",
        repeat: "daily"  // daily, weekly, monthly
    }
}
```

**eventtrigger:**
```typescript
{
    id: "trigger_2",
    type: "trigger",
    name: "notifyevent",
    config: {
        trigger_type: "event",
        event: "notification_received",
        filter: { app: "com.example.app" }
    }
}
```


**HTTP request:**
```typescript
{
    id: "action_1",
    type: "execute",
name: "API ",
    config: {
        tool: "http_request",
        method: "POST",
        url: "https://api.example.com/data",
        body: { key: "value" }
    }
}
```

**file:**
```typescript
{
    id: "action_2",
    type: "execute",
name: "log",
    config: {
        tool: "file_write",
        path: "/sdcard/logs/workflow.log",
content: "{{timestamp}} - stream"
    }
}
```

**itemitem:**
```typescript
{
    id: "action_3",
    type: "execute",
    name: "checkitemitem",
    config: {
        tool: "condition",
        expression: "{{previous_result.success}} === true"
    }
}
```

---


**issue: streamcreatefailed**
- check nodes and connections  JSON formatyesnocorrect
- correctneedfieldallalready
- verifynode ID
- checkmediumreferencenode ID yesnoin

**issue: streamnot**
- confirmstream `enabled` statefor `true`
- checktriggerconfigurationyesnocorrect
- verifytriggeritemitemyesnofull
- systemlogunderstanddetailederrorinformation

**issue: nodefailed**
- checknode config configurationyesnocomplete
- verifytoolparametersyesnocorrect
- confirmfrontnodeyesnosuccess
- nodelog

**issue: **
- confirm from and to node ID correct
- checkyesnoitemitemfield，itemitemyesnocorrect
- verifynodebetweenyesnodependent
- correct

