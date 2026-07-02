# API document: `core.d.ts`

documentdetailedintroduction `core.d.ts` filemedium API，itdonescriptenvironment。yesscriptallcanwithusingglobalfunctionandtoolobject。


thisfilescriptand Android environmentthrough、streamwithandintodataneedmost。

- **globalfunction**: `complete()` and `toolCall()` offkeyfunction。
- **`NativeInterface`**: used forandlevelcodeintolowlevelthroughinterface。
- **tool**: similar Lodash `_` objectand `dataUtils` used fordataprocesstask。

---


### globalfunction

functioninglobalscopeinneravailable，noneneedimport。

-   **`complete(result: T): void`**
yes**mostimportant**function。whenyoutoolfunctiondonetaskback，****thisfunctionendendscriptbackfinalresult。else，environmentwillwait，untiltimeout。

- **`result`**: youbackdata。throughyesincluding `success: boolean` and `message: string` fieldobject。

-   **`toolCall(toolName: string, params?: object): Promise<any>`**
used forinscriptinternalothertoolasynchronousfunction。yeslargefeature，youwillcomplexcomplextaskunderstandformanytool。

- **`toolName`**: wanttoolname。
- **`params`**: bytoolparametersobject。


nullbetweenand Android codelevelinterface。through，youthisusing `Tools` objectmediumhighlevel API。

- `callTool(toolType: string, toolName: string, paramsJson: string): string`: **（old）** synchronoustool。
- `callToolAsync(callbackId: string, ...)`: asynchronoustool。
- `setResult(result: string): void`: forscriptsettingsfinalresult。`complete()` functionyesmethodmorehighlevel。
- `setError(error: string): void`: error。
- `registerImageFromBase64(base64: string, mimeType: string): string`: willsegment base64 encodeimagedataregistertoglobalimagemedium，backe.g. `<link type="image" id="..."></link>` tagstring，cantotoolresultorchatcontentmedium，supportimagemodel。
- `registerImageFromPath(path: string): string`: fromdeviceupimagefile pathregisterimage（willautoinwantwhenconvertformat），back `<link type="image" id="..."></link>` tagstring，intoolresultmediumreferencelocalgraphorfile。
- `logInfo(message: string): void`: iteminformationlog。
- `logError(message: string): void`: itemerrorlog。
- `reportError(...)`: detailed JavaScript whenerror，includingerrortype、message、andheapstacktrace。


globalavailableobject，、similar [Lodash](https://lodash.com/) actuallyfunction，used forsimpledata。

-   `isEmpty(value: any): boolean`: checkvalueyesnofornull（e.g.，`null`、`undefined`、nullstring、nullarrayornullobject）。
-   `isString(value: any): boolean`: checkvalueyesnoforstring。
- `isNumber(value: any): boolean`: checkvalueyesnofor。
- `isBoolean(value: any): boolean`: checkvalueyesnoforvalue。
-   `isObject(value: any): boolean`: checkvalueyesnoforobject。
-   `isArray(value: any): boolean`: checkvalueyesnoforarray。
- `forEach(collection, iteratee)`: iterationset（arrayorobject）each。
- `map(collection, iteratee)`: viapairsetmediumeachconvertfunctioncreatenewarray。


used fordataformatconvertfunction。

-   `parseJson(jsonString: string): any`: will JSON formatstringparsefor JavaScript object。
-   `stringifyJson(obj: any): string`: will JavaScript objectconvertfor JSON formatstring。
- `formatDate(date?: Date | string): string`: willdayobjectorstringformatfordaystring。

### `exports` object

ifyoucurrently CommonJS modulescript，canwithusing `exports` objectexportyoutoolfunction，itscanwithbyscriptand。

```typescript
// in my_script.ts
function my_tool(params) {
    // ...
    complete({ success: true, message: "done" });
}

exports.my_tool = my_tool;
``` 