# API document: `results.d.ts`

documentinunderstand `results.d.ts` fileinscripttypesystemmedium。filenotcan API orfunction，ityes**toolsuccessbackbackdataobject TypeScript interface（Interface）**。


`results.d.ts` yestypesystem。itforeachtooloutputconcrete、type。correctwhenyouinscriptmediumtoolbackresultwhen，canwithcorrecttypeinformation。

**wantcontent:**

1. **interface**:
- `BaseResult`: yesresulttypeallincludinginterface，through `success: boolean` and `error?: string` field。

2. **foreachtoolbackdataconcreteinterface**:
thisfileforeachtype（file、、UI、systemetc.）cancanbackdataenddetailedinterface。

** (`FileContentData` and `HttpResponseData`):**
    ```typescript
// fileresultdataend
    export interface FileContentData {
        path: string;
        content: string;
        size: number;
        toString(): string;
    }

// HTTP requestresultdataend
    export interface HttpResponseData {
        url: string;
        statusCode: number;
        statusMessage: string;
        headers: Record<string, string>;
        content: string;
        // ... more properties
        toString(): string;
    }
    ```

3. **andresulttype**:
when，italsowillwillupdatainterfaceinmorehighlevel `Result` interfacemedium，e.g.will `FileContentData` in `FileContentResult` medium，backwilllightcorrectincluding `success` and `data` field。


forscripton，younotwillimportorusing `results.d.ts`。itvaluenowinand `tool-types.d.ts` medium，foryouonthroughtypesafeandcan。

**stream:**

1. youinscriptmediumtool，e.g. `await Tools.Files.read('/path/to/file')`。
2. TypeScript `Tools.Files.read` functionsignature，nowitback `Promise<FileContentData>`。
3. because `FileContentData` interfacein `results.d.ts` mediumlightcorrect，sowhenyoubackvaluewhen，IDE justcancorrectknowobjectproperty。

**actually:**

```typescript
/// <reference path="./types/index.d.ts" />

async function example() {
    const fileResult = await Tools.Files.read('/path/to/file');

// IDE know fileResult yes FileContentData type
// becausethis，whenyouinput "fileResult." when，itwillcan content, path, size etc.property。
    console.log(fileResult.content);

// ifyounotinproperty，TypeScript willwrong。
    // Error: Property 'nonExistent' does not exist on type 'FileContentData'.
    // console.log(fileResult.nonExistent);
}
```

simple，`results.d.ts` yestoolbackvalue“**databluegraph**”。itviaforoutputdataclearend，correctscriptonenvironmenttypesafeandcan，largecodeautoallverify。