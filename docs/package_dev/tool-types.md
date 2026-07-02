# API document: `tool-types.d.ts`

documentinunderstand `tool-types.d.ts` fileinscripttypesystemmedium。filenotcan API，yesfor TypeScript compileandontool**data（Metadata）**，yes**toolname**and**itsbackresulttype**betweenmapoff。


`tool-types.d.ts` want：

1. **toolnametype (Tool Name Types)**:
itwillavailabletoolperclass（File, Net, System, UI etc.）into，foreachclassstringtype（Union Type）。e.g. `FileToolName` cancanincluding `'list_files' | 'read_file' | ...`。finally，willtypemergedone `ToolName` type。

2. **toolandbackvaluemap (`ToolResultMap`)**:
yesthisfilemostoffkeypartial。itfor `ToolResultMap` interface，interfacejust**“”**，willeachconcretetoolname（string）maptothistoolsuccessback `Promise` willparseoutconcretedataendtype。

** (`ToolResultMap` interfacepartial):**
    ```typescript
    import { DirectoryListingData, FileContentData, ... } from './results';

    export interface ToolResultMap {
// file
        'list_files': DirectoryListingData;
        'read_file': FileContentData;

        'http_request': HttpResponseData;

// UI
        'get_page_info': UIPageResultData;

        // ... moremap
    }
    ```


althoughyouforscriptonnotneedwantimportorusingthisfile，itinlargeonverify，wantnowinpair `toolCall` functionsupportup。

`core.d.ts` medium `toolCall` function `ToolResultMap` largetypecapability。

```typescript
// in core.d.ts
export type ToolReturnType<T extends string> = T extends keyof import('./tool-types').ToolResultMap
    ? import('./tool-types').ToolResultMap[T]
    : any;

export declare function toolCall<T extends string>(toolName: T, ...): Promise<ToolReturnType<T>>;
```

whenyou `toolCall` when，TypeScript will：
1. checkyou `toolName` string。
2. in `ToolResultMap` mediumstringkey。
3. ifto，itjustknow `toolCall` back `Promise` willparsefortype。

**actually:**

```typescript
/// <reference path="./types/index.d.ts" />

async function example() {
    // because ToolResultMap['get_page_info'] yes UIPageResultData，
// so TypeScript know pageInfo variablestypeyes UIPageResultData。
    const pageInfo = await toolCall('get_page_info');

// becausethis，youcanwithcorrectcodeallandtypecheck。
    // a. Correct:
    console.log(pageInfo.activityName);

    // b. Error: Property 'nonExistentProp' does not exist on type 'UIPageResultData'.
    // console.log(pageInfo.nonExistentProp);
}
```

simple，`tool-types.d.ts` yesactuallynowscriptonenvironmentmedium**typesafe**and**can**offkeylevelfile，itviamapoff“”and“result”。