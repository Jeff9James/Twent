# API document: `index.d.ts`

documentinunderstand `index.d.ts` fileinscriptonenvironmentmedium。fileyestypesystem，itnotnewfeature，yes**、and**other `.d.ts` filemediumtypeandinterface。


`index.d.ts` want：

1. **importandexport (Import & Re-export)**:
itimport `core.d.ts`, `ui.d.ts`, `android.d.ts` etc.moduletype，thenagainwillitexport。oninuponlyneedwantreferencefilejustcanto API typeinformation（ `/// <reference />` throughwillautoprocess）。

2.  **buildglobal `Tools` object**:
scriptenvironmentmediummostglobalobject `Tools` yesininside。`index.d.ts` willdifferentfilenullbetween（e.g. `Files`, `Net`, `System`, `UI`, `FFmpeg`）done `Tools` object，onvia `Tools.Files.read()` 。

    ```typescript
    // index.d.ts (Conceptual)
    import { Files as FilesType } from './files';
    import { Net as NetType } from './network';
    // ... other imports

    declare global {
        const Tools: {
            Files: typeof FilesType;
            Net: typeof NetType;
            // ... other namespaces
        };
    }
    ```

3. **globalscope (Global Scope)**:
yes `index.d.ts` mostimportantfeature。itusing TypeScript `declare global` blockwillmost、mostimportantclass、functionandtypetoglobalscopemedium。youin `.ts` scriptmediumcanwithusingit，**noneneed `import` **。


via `index.d.ts`  `declare global` settings，withdown API doneforglobalavailable：


- `complete(result: any): void`: endendscriptbackresult。
- `toolCall(name: string, params?: object): Promise<any>`: inscriptinternalothertool。
- `getEnv(key: string): string | undefined`: environmentvariablesvalue。backappinner“environmentconfiguration”mediumsettingsvalue，secondfromsystemenvironmentvariablesmedium。used for API Key etc.configuration，throughscript `METADATA` medium `env` fieldstartusing。
- `getState(): string | undefined`: getcurrentstate ID（when `METADATA` `states` when）。ifcurrentnotusing states ornotmedium state，back `undefined`。


- `UINode`: UI class ( `ui.d.ts`)。
- `Intent`: used forappbetweenthrough Intent class ( `android.d.ts`)。
- `Android`: Android levelfeature ( `android.d.ts`)。
- `OkHttp`: large HTTP ( `okhttp.d.ts`)。


- `Tools`: includingwanttoolnullbetweenobject (e.g. `Tools.Files`, `Tools.UI` etc.)。
- `_`: Lodash-like actuallytool ( `core.d.ts`)。
- `dataUtils`: dataprocesstool ( `core.d.ts`)。
- `CryptoJS`: encrypttool ( `cryptojs.d.ts`)。
- `Jimp`: graphprocess ( `jimp.d.ts`)。
- `exports`: CommonJS moduleexportobject。


- in `results.d.ts` mediumbackresulttype，e.g. `UIPageResultData`, `FileContentData`, `HttpResponseData`, `GrepResultData` etc.，allinglobalavailable。


forscripton，younotneedwantand `index.d.ts` 。youonlyneedwantknow，byatfilein，youcanwithinyou `.ts` scriptmediumusingupglobal API。

forcorrectyou IDE（e.g. VS Code）cancorrectidentifyglobaltypecan，inyouscriptfileincluding：

```typescript
/// <reference path="./types/index.d.ts" />

// nowinyoucanwithusingglobal API，codeall
const page = await UINode.getCurrentPage();
await Tools.System.sleep(1000);
complete({ success: true });
``` 