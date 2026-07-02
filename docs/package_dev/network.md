# API document: `network.d.ts`

documentdetailedintroduction `network.d.ts` filemedium API，this API inscriptmediumintorequestanddatafeature。


relatedfeatureallinglobal `Tools.Net` nullbetweendown。modulefromsimplesimple GET/POST requesttosupportcompleteconfigurationhighlevel HTTP ，withandfileuploadand Cookie etc.feature。

---



-   `httpGet(url: string): Promise<HttpResponseData>`:
startsimplesimple HTTP GET request。used forfastgetcontentor REST API。

-   `httpPost(url: string, data: string | object): Promise<HttpResponseData>`:
start HTTP POST request。
- if `data` yesobject，itwillbyautofor JSON string，and `Content-Type` willbysettingsfor `application/json`。
- if `data` yesstring，itwillperforrequestsend。

-   `visit(urlOrParams: string | object): Promise<VisitWebResultData>`:
itscontent。thisfunctionsupporttype：
1. **via URL **:
- string `url` new。
        -   `Tools.Net.visit("https://example.com")`
2. **vialinkcontinue**:
- object，includingupnextback `visit_key` andwantlink `link_number`。
        -   `Tools.Net.visit({ visit_key: "some-key-from-previous-result", link_number: 3 })`
- `link_number` **from 1 start**：itpairbackcontentmedium `Results:` listmedium（e.g. `[3] ...`），withand `VisitWebResultData.links` array `index + 1`。
- `link_number` validfor `1..links.length`（notyes 0-based）。
- optionalparameters：`include_image_links: boolean`。whenfor `true` when，willinbackvaluemediumouterincluding `imageLinks`（toimagelinklist）。
- functionback `VisitWebResultData` object，itsmediumincludingtitle、content、tolinklistwithandused forback `visit_key`。


-   `http(options: object): Promise<HttpResponseData>`:
featureall HTTP requestfunction，youdetailedconfigurationrequesteach。
    -   **`options`** objectcanwithincluding：
- `url: string`: () request URL。
        -   `method?: 'GET' | 'POST' | ...`: HTTP requestmethod。
- `headers?: object`: including HTTP requestkeyvaluepairobject。
- `data?: string | object`: request。
- `timeout?: number`: timeoutwhenbetween（）。
- `followRedirects?: boolean`: yesnoauto。
- `responseType?: 'text' | 'json' | ...`: responsetype。

-   `uploadFile(options: object): Promise<HttpResponseData>`:
    using `multipart/form-data` formatuploadfile。
    -   **`options`** objectcanwithincluding：
- `url: string`: () upload URL。
- `filePath: string`: () wantuploadlocalfilepath。
        -   `method?: 'POST' | 'PUT'`: HTTP method。
- `fileFieldName?: string`: fileinsimplemediumfield。
- `formFields?: object`: otherneedwantcommittextsimplefield。
- `headers?: object`: customrequest。


-   `cookies: CookieManager`:
used for HTTP Cookie object。
- `cookies.get(domain: string): Promise<HttpResponseData>`: getdomain Cookie。
- `cookies.set(domain: string, cookies: string | object): Promise<HttpResponseData>`: fordomainsettings Cookie。
- `cookies.clear(domain: string): Promise<HttpResponseData>`: cleardomain Cookie。

**: start GET and POST request**
```typescript
async function networkRequests() {
    try {
        // GET request
        const getResponse = await Tools.Net.httpGet("https://api.github.com/users/openai");
        const userData = JSON.parse(getResponse.content);
        console.log(`OpenAI's public repos: ${userData.public_repos}`);

        // POST request
        const postData = {
            title: "foo",
            body: "bar",
            userId: 1
        };
        const postResponse = await Tools.Net.httpPost("https://jsonplaceholder.typicode.com/posts", postData);
        console.log(`POST a new post, server response: ${postResponse.statusCode}`);
        
complete({ success: true, message: "requestdone。" });
    } catch (error) {
complete({ success: false, message: `request failed: ${error.message}` });
    }
}
```

**: usinghighlevel `http` function**
```typescript
async function advancedHttp() {
    try {
        const response = await Tools.Net.http({
            url: "https://httpbin.org/headers",
            method: 'GET',
            headers: {
                "X-Custom-Header": "MyValue",
                "User-Agent": "MyScript/1.0"
            }
        });
        console.log(response.content);
        complete({ success: true, message: "highlevel HTTP requestdone。" });
    } catch (error) {
        complete({ success: false, message: `request failed: ${error.message}` });
    }
}
``` 