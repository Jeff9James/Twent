# API document: `files.d.ts`

documentdetailedintroduction `files.d.ts` filemedium API，this API inscriptmediumintofileanddirectoryallfeature。


filesystemrelatedfeatureallinglobal `Tools.Files` nullbetweendown。modulefrom、、delete，tomorehighlevelcompress、downloadetc.。

### Environment parameters

**important**：filefunctionallsupportoptional `environment` parameters，used forenvironment：

- `"android"` (default): Androidfilesystemenvironment，pathusingAndroidformat（e.g. `/sdcard/Download`）
- `"linux"`: Ubuntuenvironment，pathusingLinuxformat（e.g. `/home/user/file.txt`, `/etc/hosts`）

whenusing `"linux"` environmentwhen，systemwillautowillLinuxpathmaptoAndroidfilesystemmediumactually：
- Ubuntudirectoryat：`/data/data/<app>/files/usr/var/lib/proot-distro/installed-rootfs/ubuntu`
- e.g.：`/home/user/test.txt` willbymapto `{filesDir}/usr/var/lib/proot-distro/installed-rootfs/ubuntu/home/user/test.txt`

**using**：
```typescript
// inAndroidenvironmentfile
await Tools.Files.read("/sdcard/test.txt", "android");

// inLinuxenvironmentfile
await Tools.Files.read("/home/user/config.txt", "linux");
```

---



- `read(path: string): Promise<FileContentData>`: textfilecontent。pairatlargefile，cancanonlybackpartialcontent；wantcompletecontent，using `readFull`。
- `readFull(path: string): Promise<FileContentData>`: backtextfileallcontent。
- `readPart(path: string, partIndex: number): Promise<FilePartContentData>`: blocklargefile，backpartial。
- `write(path: string, content: string): Promise<FileOperationData>`: willtextcontentfile。iffilealreadyin，itscontentwillby。
- `writeBinary(path: string, base64Content: string): Promise<FileOperationData>`: will Base64 encodestringdecodeforintodatafile.
- `readBinary(path: string, environment?: FileEnvironment): Promise<BinaryFileContentData>`: intofilecontent，backincluding `path`、`contentBase64`（Base64 encodecontent）and `size`（sectionlargesmall）endresult。
- `list(path: string): Promise<DirectoryListingData>`: outdirectorydownfileanddirectory。
- `exists(path: string): Promise<FileExistsData>`: checkpathfileordirectoryyesnoin。
- `info(path: string): Promise<FileInfoData>`: getfileordirectorydetailedinformation，e.g.largesmall、day、permissionetc.。


-   `copy(source: string, destination: string): Promise<FileOperationData>`: copyfileordirectory。
- `move(source: string, destination: string): Promise<FileOperationData>`: orfileordirectory。
- `deleteFile(path: string): Promise<FileOperationData>`: deletefileor（delete）directory。
- `mkdir(path: string): Promise<FileOperationData>`: createnewdirectory。


- `find(path: string, pattern: string): Promise<FindFilesResultData>`: indirectorydownaccording tomode（pattern）file。
- `grep(path: string, pattern: string, options?: object): Promise<GrepResultData>`: infilemediumcorrectcodecontent。backandcontextresult。
- **`options`** objectcanwithincluding `file_pattern`（filethrough，e.g. `"*.kt"`）, `case_insensitive`（ignorelargesmall）, `context_lines`（frontbackcontext，default3）, `max_results`（mostlarge，default100）etc.parameters。
- `zip(source: string, destination: string): Promise<FileOperationData>`: willfileordirectorycompressdone zip file。
- `unzip(source: string, destination: string): Promise<FileOperationData>`: will zip compressdecompresstodirectory。
- `download(url: string, destination: string): Promise<FileOperationData>`: from URL downloadfilesavetolocal。
- alsosupportobjectparameters：`Tools.Files.download({ ... })`。
- available `url` download。
- `apply(path: string, type: "replace" | "delete" | "create", old?: string, newContent?: string, environment?: FileEnvironment): Promise<FileApplyResultData>`: **（AIfeature）** will AI donemorecanapp（merge/）tofilemedium。

    - **parametersdescription**：
        - `type`:
- `replace`: `newContent` to `old`
- `delete`: deleteto `old`
- `create`: whenfilenotinwhencreatefile（ `newContent` forcompletefilecontent，onlyused forcreate，notused for）
        - `old`: `replace` / `delete` required
        - `newContent`: `replace` / `create` required

- **create fordescription**：
- `type=create` **onlyinfilenotinwhen**。
- iffilealreadyin，notwant `type=create` graph； `deleteFile` + `write`（file），or `type=replace/delete`（local）。

- **offkey**：
1. ifneedwant**alreadyinfile**：suggested `deleteFile` again `write`，notwant `apply` 。
2. ifneedwant**alreadyinfile**： `type=replace`（or `type=delete`） `old/newContent`（or `old`）。notwantfiledeleteagain。


- `open(path: string): Promise<FileOperationData>`: requestsystemusingdefaultappopenfile。
- `share(path: string): Promise<FileOperationData>`: systemsimplefile。

**: file**
```typescript
async function readAndWriteExample() {
    const filePath = "/sdcard/Documents/my_note.txt";
    try {
// file
await Tools.Files.write(filePath, "yes。\nyes。");

// file
        const fileContent = await Tools.Files.read(filePath);
        console.log(fileContent.content);

        // deletefile
        await Tools.Files.deleteFile(filePath);

complete({ success: true, message: "fileanddeletedone。" });
    } catch (error) {
complete({ success: false, message: `filefailed: ${error.message}` });
    }
}
```

**: downloaddecompressfile**
```typescript
async function downloadAndUnzip() {
    const url = "https://example.com/archive.zip";
    const zipPath = "/sdcard/Download/archive.zip";
    const extractPath = "/sdcard/Download/my_files/";

    try {
        await Tools.Files.download(url, zipPath);
        await Tools.Files.unzip(zipPath, extractPath);
complete({ success: true, message: "filealreadydownloaddecompress。" });
    } catch (error) {
        complete({ success: false, message: `processfailed: ${error.message}` });
    }
}
```

**: code**
```typescript
async function searchCodeExample() {
    const projectPath = "/sdcard/MyProject";
    
    try {
// in Kotlin filemediumincluding "ViewModel" code
        const result = await Tools.Files.grep(projectPath, "ViewModel", {
            file_pattern: "*.kt",
            case_insensitive: false,
            max_results: 50
        });
        
console.log(`to ${result.totalMatches} item，in ${result.matches.length} filemedium`);
        
// processresult
        result.matches.forEach(fileMatch => {
            console.log(`file: ${fileMatch.filePath}`);
            fileMatch.lineMatches.forEach(line => {
                console.log(`  ${line.lineNumber}: ${line.lineContent}`);
            });
        });
        
        complete({ success: true, result });
    } catch (error) {
complete({ success: false, message: `failed: ${error.message}` });
    }
}
``` 