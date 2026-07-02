/*
    to TypeScript/JavaScript AI toolon (v2.0 detailed)
    ====================================================================

    for，yesotherscript（e.g.Python）pairTypeScript/JavaScriptnoton。
    Iwillfrommoststart，stepstepyoubuildfeaturecomplete、endAItool，detailedunderstandeachstepback“for”。
*/


// =================================================================
// =================================================================
/*
    instartbefore，youneedwantknow，youcodenotyesintruenullmedium。itinspecial“”environmentmedium。
    environmentforyouglobalavailablefunctionandobject，mostimportant：

    1. `complete(result: object)`:
       - yesyoutoolandAIsystemthrough【】。
       - whenyoutoolfinish，nonesuccessalsoyesfailed，allfunctionbackresult。
       - AIwillaccording toyoufunctionobjectcontent，nextfor。

    2. `exports`:
       - yesspecialobject，youcanwithityesyoucodefile“publicinterface”。
       - youneedwantwillyoutoolfunction“”to `exports` objectup，AIonlycantoit。
       - : `exports.myToolName = myToolFunction;`

    3. `Tools`:
       - yesbuilt-intool，verymanyactuallyfeature，e.g.file、request、systemcommandetc.。
       - Iinmediumwillto `Tools.System.sleep()` asynchronous。

    codeallinTypeScriptfile（.ts）medium。TypeScriptyesJavaScript，it“typesystem”，
    canImore、morenoteasyoutwrongcode。
*/


// =================================================================
// =================================================================
/*
    partialwilldetailedintroductionAItoolneedJS/TS，foreachknowidentifycode。
*/

/*
    - `const` (constants): used forlightvaluenotwillagainvariables。yeslight，canletcodemorecan。
    - `let` (variables): used forlightvaluewillcancanneedwantbyvariables。
*/
function variable_example() {
    const toolName = "My Greeter Tool"; // ，toolNamejustnotcanagainbyvalue
    let executionCount = 0;           // executionCount valuecanwith
    console.log(`toolname: ${toolName}`);

    executionCount = executionCount + 1;
    console.log(`yes ${executionCount} next。`);

    // toolName = "New Name";
}


// --- 1.2 datatype (Data Types) ---
/*
    TypeScript Idatatype，largemissingwhenerror。
    - `string`: textstring。
    - `number`: （or）。
    - `boolean`: value (`true` or `false`)。
    - `object`: object，keyvaluepairset，similaratPythondictionary。
    - `array`: array，datalist，similaratPythonlist。
    - `any`: specialtype，“typeallcanwith”。using，becauseitwillTypeScript。
*/
function data_types_example() {
    const userName: string = "Alice";
    const userAge: number = 30;
    const isActive: boolean = true;

    const userInfo: { name: string; age: number; premium: boolean } = {
        name: "Bob",
        age: 25,
        premium: false
    };
    console.log(`${userInfo.name} yearyes ${userInfo.age}`);

    const permissions: string[] = ["read", "write", "execute"];
    console.log(`userpermissionyes: ${permissions[0]}`);

    permissions.forEach(permission => {
        console.log(`permission: ${permission}`);
    });
}
// data_types_example();


/*
    - `async function`: yesAItoolfunction。`async` offkeylightthisfunctioninternalcancanincludingneedwant“wait”。
    - `await`: in `async` functioninternalusing。itwillpausefunction，untilitsbackasynchronous（throughyes`Promise`）done，thenbackresult。
    - `Promise<T>`: asynchronousfinaldone（orfailed）result。`async` functionbackvalueyes`Promise`。
      e.g. `Promise<string>` asynchronousfunctionfinalwillbackstring。
*/
async function async_function_example(name: string): Promise<string> {
    console.log(`start ${name} send...`);

    await Tools.System.sleep(1500);

    const greetingMessage = `you, ${name}! asynchronousalready。`;
    console.log(greetingMessage);

    return greetingMessage;
}
// async_function_example("Charlie");


// --- 1.4 errorprocess (Error Handling) ---
/*
    - `try...catch`: yesprocessinerror，pairattooloffimportant。
    - `throw new Error(...)`: whenfunctionnotdownwhen，“out”error，interruptcurrent`try`block，by`catch`block。
*/
function error_handling_example(input: any) {
    try {
        console.log("processinput...");

        if (typeof input !== 'string' || input.trim() === '') {
            throw new Error("inputyesnon-nullstring。");
        }

        console.log(`inputvalid，contentyes: "${input}"`);
        return { success: true, data: input };

    } catch (error) {
        console.error("error!");
        console.error(`error: ${error.message}`); // error.message includingIoutwheninformation

        return { success: false, message: error.message };
    }
}


// =================================================================
// =================================================================
/*
    e.g.front，AItooljustyesfunction，itvia `complete()` functionandAIsystem。
    downyesmost、endcompleteAItool，Iforitsmediumoffkeypartialadd。
*/
async function simple_greeter_tool(params: { user_name: string }) {
    try {
        const { user_name } = params;

        if (!user_name) {
            throw new Error("parameters 'user_name' missing，nonedone。");
        }

        const greeting = `you, ${user_name}! toAItool。`;

        complete({
            success: true,
            data: greeting
        });

    } catch (error) {
        console.error("simple_greeter_tool failed:", error);

        complete({
            success: false,
            message: `toolfailed: ${error.message}`
        });
    }
}


// =================================================================
// =================================================================
/*
    Ialreadyviatoolfunction，AIe.g.knowitin、featureand？
    needwant：
    1. `METADATA` (data): justyestool“description”。
    2. `exports` (export): yestoolfunction“register”tosysteminside。

    --- 3.1 understand METADATA ---
    file ` METADATA ... ` blockjustyesdescription。AIinwhenwillparseit。
    - `name`: (string) toolID。
    - `description`: (string) pairtooldetaileddescription。
    - `tools`: (array) array，includingthisfilemediumavailabletool。
      - `name`: (string) simpletoolfunction。【】andback `exports` mediumusingfinishall。
      - `description`: (string) pairtoolcancleardescription。AIwillaccording todescriptionwhenit。
      - `parameters`: (array) thistoolneedwantparameters。
        - `name`: (string) parameters。
        - `description`: (string) pairparametersdescription。
        - `type`: (string) parameterstype (e.g., 'string', 'number', 'boolean')。
        - `required`: (boolean) parametersyesnoyesneed。
*/

/* METADATA
{
    "name": "greeter_tool_v2",
    "description": { "zh": "manytypetool。", "en": "A tutorial tool package that demonstrates multiple greeting methods." },
    "tools": [
        {
            "name": "greet",
            "description": { "zh": "send。", "en": "Send a standard greeting to a specified person." },
            "parameters": [
                {
                    "name": "user_name",
                    "description": { "zh": "want。", "en": "Name of the person to greet." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "system_inspector",
            "description": { "zh": "getdevicewantinformation，inuserHOMEdirectorydownmodefile。", "en": "Get device summary information and find files matching a pattern under the user's HOME directory." },
            "parameters": [
                {
                    "name": "search_pattern",
                    "description": { "zh": "used forfilethroughmode，e.g.：'*.txt' or 'documents/*.pdf'。", "en": "Glob pattern for file search, e.g. '*.txt' or 'documents/*.pdf'." },
                    "type": "string",
                    "required": true
                }
            ]
        }
    ]
}
*/

/*
    `exports` yesnullobject，waityou。
    youwillyoutoolfunctionvalue `exports` objectproperty，propertyand `METADATA` mediumtool `name` finishall。
    only，AIonlycan“description”and“actuallyfunctionactuallynow”offstart。

    `exports.greet = simple_greeter_tool;`

    upcodeyes：
    “whenAIwantfor 'greet' toolwhen， `simple_greeter_tool` function。”
    (Iwillinfinallyintoexport，sowhen)
*/


// =================================================================
// =================================================================
/*
    whenitemlarge，youcancanwillverymanyfunction、variables。ifallinglobal（filelevel），veryeasyandothertoolorsystemconflict。
    IIFE (Immediately Invoked Function Expression - i.e.function) yesresolveissueviaJSmode。

    ityes `(function() { ... })();`
    - `(function() { ... })` anonymousfunction。
    - finally `()` “i.e.”anonymousfunction。

    placeyescreate“privatescope”。inIIFEinternallightvariablesorfunction，inexternalallyesnotcan，fromglobalnullbetween。
    Icanwithvia `return` ，selectwillneedwantpublicfunctionout。
*/

const greeterToolBox = (function () {

    const version = "2.0";

    function logWithTimestamp(message: string) {
        const timestamp = new Date().toLocaleTimeString();
        console.log(`[${timestamp}][v${version}] ${message}`);
    }

    async function performGreeting(params: { user_name: string }) {
        try {
            logWithTimestamp(`starttool，parameters: ${JSON.stringify(params)}`);
            const { user_name } = params;
            if (!user_name) {
                throw new Error("parameters 'user_name' missing。");
            }
            const greeting = `you, ${user_name}! (IIFEmode v${version})`;
            complete({ success: true, data: greeting });
        } catch (error) {
            logWithTimestamp(`toolfailed: ${error.message}`);
            complete({ success: false, message: error.message });
        }
    }

    // --- publicinterface ---
    return {
        greet: performGreeting
    };

})(); // noteinside，functionbyi.e.

// `exports.greet = greeterToolBox.greet;`


// =================================================================
// =================================================================
/*
    upcode，i.e.usingIIFE，`performGreeting` functioninternalrepeat `try/catch` and `complete()` 。
    initemmedium，repeatcode（boilerplate）yes。

    Icanwithcreate `wrapper` () functionendtyperepeat。
    Wrapper clear：
    1. “function”forinput。
    2. ininternal `try/catch` safe。
    3. function，waititsresult。
    4. nonesuccessalsoyesfailed，allbyit `complete()` backformatresult。

    ，Itoolfunctionjustcanwith：onlyoffinput、processandoutput（via`return`and`throw`），
    finishallnotwill `try/catch` and `complete` templatecode。
*/


const finalTool = (function () {

    async function wrap(coreFunction: (params: any) => Promise<any>, params: any) {
        try {
            const result = await coreFunction(params);

            complete({
                success: true,
                message: "toolsuccess。",
                data: result // willfunctionbackvaluedatafield
            });

        } catch (error: any) {
            console.error(`tool [${coreFunction.name}] whentoerror:`, error);

            complete({
                success: false,
                message: `error: ${error.message}`, // willerrorinformationmessagefield
                error_stack: error.stack // completeerrorheapstackwithdebug
            });
        }
    }

    // =================================================
    // =================================================

    async function greet_core_logic(params: { user_name: string }): Promise<string> {
        if (!params.user_name || params.user_name.trim() === '') {
            throw new Error("user_name notcanfornull。");
        }
        const greeting = `you, ${params.user_name}! yesusingWrappermodetool。`;
        return greeting;
    }

    async function inspect_system_core_logic(params: { search_pattern: string }): Promise<object> {
        if (!params.search_pattern) {
            throw new Error("search_pattern notcanfornull。");
        }

        console.log(`startsystemcheck，mode: '${params.search_pattern}'`);

        // 1. first，getdeviceinformation
        console.log("currentlygetdeviceinformation...");
        const deviceInfo = await Tools.System.getDeviceInfo();
        console.log("deviceinformationgetsuccess。");

        console.log(`currentlydirectory ('~') downfile，mode: '${params.search_pattern}'`);
        const foundFiles = await Tools.Files.find('~', params.search_pattern);
        console.log("filesuccess。");

        return {
            device: deviceInfo,
            files: foundFiles
        };
    }


    // =================================================
    // =================================================

    async function greet_exported_function(params: { user_name: string }) {
        await wrap(greet_core_logic, params);
    }

    async function inspect_system_exported_function(params: { search_pattern: string }) {
        await wrap(inspect_system_core_logic, params);
    }


    return {
        greet: greet_exported_function,
        system_inspector: inspect_system_exported_function
    };

})();


// =================================================================
// =================================================================
/*
    environmentlargeglobalobject `Tools`，ityesyouandexternalwant。
    `Tools` objectbydonemanymodule，eachmoduleclassfeature。

    wantmoduleincluding：
    - `Tools.System`: systemlevel。
      - `getDeviceInfo()`: getdeviceinformation（、systemversionetc.）。
      - `sleep(ms)`: lettoolpause。
      - `exec(command)`: shellcommand。
    - `Tools.Files`: filesystem。
      - `read(path)`: filecontent。
      - `write(path, content)`: contenttofile。
      - `find(directory, pattern)`: indirectorymediummodefile。
      - `remove(path)`: deletefileordirectory。
    - `Tools.Net`: 。
      - `fetch(url, options)`: startHTTPrequest，similaratmedium`fetch`。
    - `Tools.UI`: anddeviceUI（highlevelfeature）。
      - `getScreenshot()`: getcurrentgraph。
      - `findAndClick(text)`: includingtextUI。
    - `Tools.Memory`: feature。
      - `query(query)`: 。
      - `create(title, content, ...)`: createnew。
      - `update(oldTitle, updates)`: update。
      - `deleteMemory(title)`: delete。
      - `link(sourceTitle, targetTitle, ...)`: link。
    - `Tools.FFmpeg`: videoprocess（highlevelfeature）。

     `Tools` functionallyes【asynchronous】，youusing `await` it，
    anditcodeat `async` functioninternal。

    inup `Part 5` medium，Ialreadyviaforyoue.g.actuallynowfor `system_inspector` newtool。
    itfinish：
    1. e.g.infunctionmedium `Tools.System.getDeviceInfo()` and `Tools.Files.find()`。
    2. e.g.permanyasynchronoustool，waiteachdonebackagainintonext。
    3. e.g.willdonetoI `Wrapper` modemedium。

    time `Part 5` medium `inspect_system_core_logic` functionactuallynow，
    ityesyouusingbuilt-in `Tools` moststart。
*/


// ==========================================
// finalexport (Final Export)
// ==========================================
exports.greet = finalTool.greet;
exports.system_inspector = finalTool.system_inspector;

/*
    🎓 ! youalreadyviafinishfromtocompleteonstream。

    nowintimedownIbuildfinalcode：
    1. ****: codetool。
    2. **tool+complete()**: understandAItoolandandsystem。
    3. **Metadata+exports**: wille.g.letAI“now”“using”youtool。
    4. **IIFEmode**: wille.g.viascopecode，conflict，codemoremodule。
    5. **Wrappermode**: wille.g.via“”and“templatecode”moresimple、more、moreeasyattoolcode。
    6. **built-intool `Tools`**: wille.g.systemlargetoolandfile、andsysteminto。

    “Wrapper + IIFE + Tools”yesthroughactuallyverifymostactually，suggestedyouinontoolwhenusingit。
*/ 