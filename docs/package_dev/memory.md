# API document: `memory.d.ts`

documentdetailedintroduction `memory.d.ts` filemedium API，this API largefeature，youcreate、、update、delete，withandinbetweenoffoff。


relatedfeatureallinglobal `Tools.Memory` nullbetweendown。systemyesknowidentify，support：
- betweenofflink
- file
- taganddata

- ** (Memory)**: knowidentifysimple，includingtitle、content、dataetc.information。
- ****: based oncontentoffkeycan。
- **link**: betweenoffoff，canwith"related"、"because"、"including"etc.off。
- **file**: used forandclasslevellevelend。

---


### `query(query: string, folderPath?: string, threshold?: number, limit?: number): Promise<string>`

send，usingtomostrelated。

- **`query`**: **()** youissueoroffkey，withstring。
- **`folderPath`**: **optional**。tofilepath。ifnot，inmedium。
- **`threshold`**: **optional** (default 0.35)。value， 0.0-1.0。onlybackhighatthisvalueresult。valuemorehigh，resultmorecorrectcancanless。
- **`limit`**: **optional** (default 5)。backmostlargeresult， 1-20。

- **backvalue**: `Promise`，successwhenparseforstring，includingfrommediumtorelatedinformation。


```typescript
async function searchMemories() {
    try {
const result1 = await Tools.Memory.query("e.g.settingsonenvironment？");
console.log("result:\n" + result1);

// infilemedium
        const result2 = await Tools.Memory.query(
            "Python configuration",
"/itemdocument/back",
            0.5,
            10
        );
console.log("fileresult:\n" + result2);

complete({ success: true, message: "success" });
    } catch (error) {
complete({ success: false, message: `failed: ${error.message}` });
    }
}
```

### `getByTitle(title: string, chunkIndex?: number, chunkRange?: string, query?: string): Promise<string>`

viacorrecttitlegetcontent。

- **`title`**: **()** correcttitle。
- **`chunkIndex`**: **optional**。pairatdocumenttype，wantgetblock。
- **`chunkRange`**: **optional**。pairatdocumenttype，wantgetblock（e.g. "3-7"）。
- **`query`**: **optional**。indocumentmediumintostring。

- **backvalue**: `Promise`，successwhenparseforcontentstring。


```typescript
async function getMemoryByTitle() {
    try {
// getcomplete
const content = await Tools.Memory.getByTitle("API using");
        console.log(content);

// getdocumentblock
        const chunk = await Tools.Memory.getByTitle("longdocument", 5);
console.log("5blockcontent:\n" + chunk);

// getdocumentblock
        const chunks = await Tools.Memory.getByTitle("longdocument", undefined, "3-7");
console.log("3-7blockcontent:\n" + chunks);

complete({ success: true, message: "getsuccess" });
    } catch (error) {
        complete({ success: false, message: `getfailed: ${error.message}` });
    }
}
```

### `create(title: string, content: string, contentType?: string, source?: string, folderPath?: string): Promise<string>`

createnew。

- **`title`**: **()** title，thisyes。
- **`content`**: **()** content。
-   **`contentType`**: **optional** (default "text/plain")。contenttype，e.g. "text/plain", "text/markdown", "application/json" etc.。
- **`source`**: **optional** (default "ai_created")。identify。
- **`folderPath`**: **optional** (default "")。infilepath。

- **backvalue**: `Promise`，successwhenparseforcreatesuccessmessagestring。


```typescript
async function createNewMemory() {
    try {
// createsimplesimpletext
        await Tools.Memory.create(
"itemstartstep",
"1. repository\n2. installdependent\n3. configurationenvironmentvariables\n4. onservice"
        );

// create Markdown format
        await Tools.Memory.create(
            "API document",
            "# REST API\n\n## endpoint\n\n- GET /api/users\n- POST /api/users",
            "text/markdown",
            "manual_input",
            "/document/API"
        );

// create JSON data
        const configData = {
            database: { host: "localhost", port: 5432 },
            cache: { enabled: true, ttl: 3600 }
        };
        await Tools.Memory.create(
"onenvironmentconfiguration",
            JSON.stringify(configData, null, 2),
            "application/json",
            "config_export",
            "/configuration"
        );

complete({ success: true, message: "createsuccess" });
    } catch (error) {
        complete({ success: false, message: `createfailed: ${error.message}` });
    }
}
```

### `update(oldTitle: string, updates?: UpdateOptions): Promise<string>`

updatenowproperty。

- **`oldTitle`**: **()** wantupdatecurrenttitle。
-   **`updates`**: **optional**。includingwantupdatefieldobject：
    -   `newTitle?: string`: newtitle。
    -   `content?: string`: newcontent。
    -   `contentType?: string`: newcontenttype。
- `source?: string`: newidentify。
- `credibility?: number`: can (0.0-1.0)。
- `importance?: number`: important (0.0-1.0)。
- `folderPath?: string`: newfilepath。
- `tags?: string`: tag（string）。

- **backvalue**: `Promise`，successwhenparseforupdatesuccessmessagestring。


```typescript
async function updateMemory() {
    try {
        // updatecontent
await Tools.Memory.update("itemstartstep", {
content: "1. repository\n2. installdependent\n3. configurationenvironmentvariables\n4. database\n5. onservice"
        });

// tonewfile
await Tools.Memory.update("temporary", {
newTitle: "importantwill",
folderPath: "/will/2024",
            importance: 0.9,
tags: "will,important,2024"
        });

// updatedata
        await Tools.Memory.update("externaldata", {
            credibility: 0.6,
            source: "third_party_api"
        });

complete({ success: true, message: "updatesuccess" });
    } catch (error) {
        complete({ success: false, message: `updatefailed: ${error.message}` });
    }
}
```

### `deleteMemory(title: string): Promise<string>`

permanentdelete。

- **`title`**: **()** wantdeletetitle。

- **backvalue**: `Promise`，successwhenparsefordeletesuccessmessagestring。

**note**: thisnotcan。deleteback，anditsrelatedlinkalsowillby。


```typescript
async function deleteOldMemory() {
    try {
// deletenotagainneedwant
await Tools.Memory.deleteMemory("throughtemporary");
        
console.log("alreadydelete");
complete({ success: true, message: "deletesuccess" });
    } catch (error) {
        complete({ success: false, message: `deletefailed: ${error.message}` });
    }
}
```

### `link(sourceTitle: string, targetTitle: string, linkType?: string, weight?: number, description?: string): Promise<MemoryLinkResultData>`

inbetweencreateofflink。

- **`sourceTitle`**: **()** title。
- **`targetTitle`**: **()** title。
- **`linkType`**: **optional** (default "related")。linktype，descriptionbetweenoff。type：
    -   `"related"`: related
- `"causes"`: becauseoff（）
- `"explains"`: understandoff（understand）
- `"part_of"`: includingoff（yespartial）
- `"prerequisite"`: frontoff（yesfront）
- `"contradicts"`: off
- **`weight`**: **optional** (default 0.7)。link， 0.0-1.0。valuemorehighoffmore。
- **`description`**: **optional** (default "")。pairlinkoffdetaileddescription。

- **backvalue**: `Promise`，successwhenparseforincludinglink `MemoryLinkResultData` object。


```typescript
async function linkMemories() {
    try {
        // createsimplesimplerelatedlink
        await Tools.Memory.link(
"Python ",
"Python into"
        );

// createbecauseofflink
        await Tools.Memory.link(
"databasefailed",
            "appstarterror",
            "causes",
            0.9,
"databasefailedappnonestart"
        );

// createunderstandofflink
        await Tools.Memory.link(
"REST API ",
"item API ",
            "explains",
            0.8,
"REST understandI API "
        );

// createfrontofflink
        await Tools.Memory.link(
"environmentconfiguration",
"itemdeploystream",
            "prerequisite",
            1.0,
"doneenvironmentconfigurationonlycandeploy"
        );

complete({ success: true, message: "linkcreatesuccess" });
    } catch (error) {
        complete({ success: false, message: `linkfailed: ${error.message}` });
    }
}
```

---



createitemrelatedknowidentify，includingdocument、configurationandmostactually。

```typescript
async function buildKnowledgeBase() {
    try {
// createitem
        await Tools.Memory.create(
"item",
"yesbased on Android AI assistantapp，autoscriptcapability...",
            "text/markdown",
            "manual_input",
"/item"
        );

// createstackdocument
        await Tools.Memory.create(
"stack",
            "- Kotlin\n- Android SDK\n- TypeScript\n- Vector Database",
            "text/markdown",
            "manual_input",
"/item/"
        );

// createdescription
        await Tools.Memory.create(
"system",
"usinglevel：UIlevel -> level -> datalevel...",
            "text/markdown",
            "manual_input",
"/item/"
        );

// linkoff
await Tools.Memory.link("stack", "item", "part_of");
await Tools.Memory.link("system", "item", "explains");

complete({ success: true, message: "knowidentifybuilddone" });
    } catch (error) {
        complete({ success: false, message: `buildfailed: ${error.message}` });
    }
}
```


usingtimeuserissue。

```typescript
async function answerQuestion(question: string) {
    try {
// inmediumrelatedinformation
        const searchResults = await Tools.Memory.query(
            question,
undefined, // file
0.4, // mediumetc.value
            5           // backfront5result
        );

        if (searchResults && searchResults.trim().length > 0) {
console.log("torelatedinformation:");
            console.log(searchResults);
            
            complete({
                success: true,
message: "issuetimesuccess",
                answer: searchResults
            });
        } else {
            complete({
                success: false,
message: "nottorelatedinformation"
            });
        }
    } catch (error) {
complete({ success: false, message: `failed: ${error.message}` });
    }
}

// using
answerQuestion("e.g.configurationdatabase？");
```


andupdate。

```typescript
async function organizeMemories() {
    try {
// updatethroughwhen
await Tools.Memory.update("old API document", {
newTitle: "API document v1.0 (already)",
            importance: 0.3,
tags: ",historyversion"
        });

        // createnewversion
        await Tools.Memory.create(
            "API document v2.0",
            "latest API documentcontent...",
            "text/markdown",
            "manual_input",
            "/document/API"
        );

// versionoff
        await Tools.Memory.link(
"API document v1.0 (already)",
            "API document v2.0",
            "related",
            0.5,
            "v2.0 yes v1.0 upgradeversion"
        );

// deletenotagainneedwanttemporary
await Tools.Memory.deleteMemory("temporarytest");

complete({ success: true, message: "done" });
    } catch (error) {
complete({ success: false, message: `failed: ${error.message}` });
    }
}
```


createand，knowidentifyoff。

```typescript
async function createLearningNotes() {
    try {
// create
        await Tools.Memory.create(
"JavaScript ",
"yesfunctioncanwithitsexternalscopevariables...",
            "text/markdown",
            "learning",
"//JavaScript"
        );

        await Tools.Memory.create(
            "JavaScript scope",
"scopevariablescan...",
            "text/markdown",
            "learning",
"//JavaScript"
        );

        await Tools.Memory.create(
"JavaScript highfunction",
"highfunctionyesfunctionforparametersorbackfunctionfunction...",
            "text/markdown",
            "learning",
"//JavaScript"
        );

// knowidentifyoff
        await Tools.Memory.link(
            "JavaScript scope",
"JavaScript ",
            "prerequisite",
            0.9,
"understandscopeyesunderstandfront"
        );

        await Tools.Memory.link(
"JavaScript ",
"JavaScript highfunction",
            "related",
            0.7,
"used foractuallynowhighfunction"
        );

complete({ success: true, message: "createdone" });
    } catch (error) {
        complete({ success: false, message: `createfailed: ${error.message}` });
    }
}
```

---



- usingclear、descriptiontitle
- usingspecial
- title
- using


- usingfileintoclass
- forimportantsettingswhen `importance` value
- using `tags` intomanyclass
- cleanupthroughwhen


- usinginto
- according toneed `threshold` value：
- 0.2-0.3: wide，backmoreresult
- 0.4-0.5: ，largemany
- 0.6-0.8: ，onlybackhighrelatedresult
- settings `limit` resultthroughmany


- select `linkType` descriptionoff
- using `weight` off
- add `description` descriptionlinkbecause
- createdependent


- settings `credibility` identifyinformationcan
- using `source` information
-   via `contentType` lightcorrectcontentformat
- `tags` actuallynowclass

### 6. errorprocess

- startusing try-catch
- checkyesnoinagainintoupdateordelete
- verifytitle
- processnoneresult

---


**issue: backresult**
- low `threshold` valuewide
- checkyesnoclear
- confirmcorrectactuallyin
- usingdifferentoffkey

**issue: createfailed**
- checktitleyesnoalreadyin（title）
-   verify `folderPath` formatyesnocorrect
- correct `content` notfornull
-   check `contentType` yesnovalid

**issue: updatefailed**
- confirm `oldTitle` correctnow
- ifwant，correct `newTitle` notandotherconflict
-   checkupdatefieldvalueyesnovalid

**issue: linkcreatefailed**
- confirmandallin
- check `weight` valueyesnoin 0.0-1.0 inner
- createrepeatlink
- correct `linkType` value

**issue: resultnotcorrect**
- `threshold` value
- usingmoreconcrete
- checkcontent
- using `folderPath`

