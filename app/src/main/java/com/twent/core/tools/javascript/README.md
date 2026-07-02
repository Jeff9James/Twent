
JavaScript toolyestypefeaturelargescript，in Android appmediumusing JavaScript customtoolandnowtoolsystemdone。actuallynow WebView JavaScript code，andcodecapability。


- **complete JavaScript support**：using ES6+ JavaScript
- ** JS **：built-intool，e.g. Lodash feature
- **tooldone**：via `toolCall` functionandnowtoolsystemnonepair
- **parameters**：supportvia `params` objectparameters
- **resultback**：using `complete()` functionbackresult
- **errorprocess**：support JavaScript try-catch errorprocess
- **asynchronous**：support Promise andasynchronous/waitmode



JavaScript toolusing JavaScript ，support ES6+ feature：

```javascript
// usingparameters
const userId = params.userId;

// and
const result = Math.sqrt(16) + Math.pow(2, 3);

// usingfunctionand
const isEmpty = _.isEmpty([]);

// backresult
complete({
    status: "success",
    data: result
});
```

### parametersusing

parametersvia `params` object，canwith：

```javascript
// parameters
const query = params.query || "default";
const limit = parseInt(params.limit) || 10;

// usingparameters
console.log(`: ${query}, : ${limit}`);
```


using `toolCall` functionothertool：

```javascript
// format: toolCall(tooltype, toolname, parametersobject)
const result = toolCall("default", "calculate", {
    expression: "sqrt(16) + pow(2, 3)"
});

// usingresult
console.log("result:", result);
```

toolcanwithorinitemitemmediumusing：

```javascript
// itemitem
if (toolCall("default", "file_exists", { path: "/sdcard/my_file.txt" })) {
    const fileContent = toolCall("default", "read_file", { path: "/sdcard/my_file.txt" });
    // processfilecontent
}
```

### backresult

using `complete()` functionbackresult：

```javascript
// backsimplesimplevalue
complete("success");

// backcomplexcomplexobject
complete({
    status: "success",
    data: {
        id: 123,
        name: "testdata",
        items: [1, 2, 3]
    },
    timestamp: new Date().toISOString()
});
```

ifnotlightcorrect `complete()`，scriptwillautobackdefaultresult。

### errorprocess

using JavaScript errorprocess：

```javascript
try {
    // cancanoutwrongcode
    const data = JSON.parse(invalidJson);
    complete(data);
} catch (e) {
    // processerror
console.log("error:", e.message);
    complete({
        status: "error",
        message: e.message
    });
}
```



actuallyfunction：

```javascript
// typecheck
_.isString("test");  // true
_.isNumber(42);      // true
_.isArray([1,2,3]);  // true
_.isObject({a:1});   // true

// set
_.isEmpty([]);       // true
_.forEach([1,2,3], item => console.log(item));
_.map({a:1, b:2}, (v, k) => `${k}=${v}`);  // ["a=1", "b=2"]
```


dataprocessfunction：

```javascript
// JSONprocess
const obj = dataUtils.parseJson('{"name":"test"}');
const json = dataUtils.stringifyJson({name:"test"});

// dayformat
const formattedDate = dataUtils.formatDate(new Date());
```



```javascript
const a = 5;
const b = 7;
const result = a * b + Math.sqrt(a*a + b*b);
complete(result);  // back 43.6023
```


```javascript
const query = params.query || "default";
const searchResult = toolCall("default", "search", {
    query: query,
    maxResults: 10
});
complete({
    query: query,
    results: searchResult
});
```

### dataprocess

```javascript
// JSONdata
const data = {
    users: [
{ id: 1, name: "", age: 28 },
{ id: 2, name: "", age: 32 },
{ id: 3, name: "", age: 45 }
    ]
};

// dataprocess
const userNames = data.users.map(user => user.name);
const averageAge = data.users.reduce((sum, user) => sum + user.age, 0) / data.users.length;

complete({
    names: userNames,
    averageAge: averageAge
});
```


and OperScript ，JavaScript toolwithdown：

1. ****：usingusing JavaScript ，noneneedcustom
2. **built-infeature**： JavaScript built-infeatureand
3. **system**：canwithdonelargenow JavaScript
4. **ontoolsupport**：done JavaScript IDE andontoolsupport
5. **moreerrorprocess**：using try-catch errorprocess
6. **morelargedataprocess**：supportnow JavaScript arrayandobjectmethod
7. **asynchronoussupport**：support Promise、async/await etc.nowasynchronousmode

## incodemediumusing JavaScript tool

```kotlin
// get JavaScript toolmanagerinstance
val jsToolManager = JsToolManager.getInstance(context, packageManager)

// createwanttool
val tool = AITool(
    name = "CustomJsTool",
    parameters = listOf(
        ToolParameter(name = "param1", value = "value1"),
        ToolParameter(name = "param2", value = "value2")
    )
)

// script
val script = """
    const result = "processparameters: " + params.param1 + ", " + params.param2;
    complete(result);
"""
val result = jsToolManager.executeScript(script, tool)

// processresult
if (result.success) {
println("scriptresult: ${result.result}")
} else {
println("scriptfailed: ${result.error}")
}
``` 