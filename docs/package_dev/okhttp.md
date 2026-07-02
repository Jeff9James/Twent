# API document: `okhttp.d.ts`

documentdetailedintroduction `okhttp.d.ts` filemedium API。itforscriptenvironmentlarge、based on Java [OkHttp3](https://square.github.io/okhttp/) HTTP 。


and `Tools.Net.http` ，global `OkHttp` objectmorehighlevel、moreobject、canconfigurationmorerequestinterface。ityoucreatecancomplexinstance，，usingbuildmode（Builder Pattern）complexcomplexrequest。

-   **`OkHttp`**: globalobject，used forcreate `OkHttpClient` instance。
-   **`OkHttpClientBuilder`**: used forconfigurationandbuild `OkHttpClient`。
- **`OkHttpClient`**: used for HTTP requestinstance。
- **`RequestBuilder`**: used forconcrete `HttpRequest` object。
- **`HttpRequest`**: i.e.willbyrequest。
- **`Response`**: fromservicebackresponse。

---


yesglobalavailableobject，forcreate HTTP 。

-   `newClient(): OkHttpClient`:
createdefaultconfiguration `OkHttpClient` instance。

-   `newBuilder(): OkHttpClientBuilder`:
create `OkHttpClientBuilder` instance，youcustomconfiguration。

---


via `OkHttp.newBuilder()` getbuilderinstance，youcanwithwithdownmethodintoconfiguration：

- `connectTimeout(timeout: number): OkHttpClientBuilder`: settingstimeoutwhenbetween（）。
- `readTimeout(timeout: number): OkHttpClientBuilder`: settingstimeoutwhenbetween（）。
- `writeTimeout(timeout: number): OkHttpClientBuilder`: settingstimeoutwhenbetween（）。
- `followRedirects(follow: boolean): OkHttpClientBuilder`: settingsyesnoauto。
- `retryOnConnectionFailure(retry: boolean): OkHttpClientBuilder`: settingsinfailedwhenyesnoautoretry。
- `addInterceptor(interceptor: function): OkHttpClientBuilder`: addrequest。
- `build(): OkHttpClient`: doneconfigurationbuild `OkHttpClient` instance。

---


you `OkHttpClient` instance，justcanwithitsendrequest。

-   `newRequest(): RequestBuilder`:
get `RequestBuilder` instance，used forfromstartbuildrequest。

-   `execute(request: HttpRequest): Promise<Response>`:
alreadyviabuild `HttpRequest` object。

- **method**:
    -   `get(url: string, headers?: object): Promise<Response>`
    -   `post(url: string, body: any, headers?: object): Promise<Response>`
    -   `put(url: string, body: any, headers?: object): Promise<Response>`
    -   `delete(url: string, headers?: object): Promise<Response>`

---

## buildrequest (`RequestBuilder`)

via `client.newRequest()` getbuilderinstance，youcanwithwithdownmethodrequest：

-   `url(url: string): RequestBuilder`: settingsrequest URL。
-   `method(method: string): RequestBuilder`: settings HTTP method (GET, POST, etc.)。
- `header(name: string, value: string): RequestBuilder`: addsimplerequest。
- `headers(headers: object): RequestBuilder`: addrequest。
- `body(body: any, type?: 'text' | 'json' | 'form' | 'multipart'): RequestBuilder`: settingsrequestandtype。
- `jsonBody(data: any): RequestBuilder`: `body(data, 'json')` fast。
- `formParam(name: string, value: string): RequestBuilder`: addsimpleparameters。
- `multipartParam(name: string, value: string, contentType?: string): RequestBuilder`: add multipart parameters。
- `build(): HttpRequest`: donebuild `HttpRequest` object。

---

## processresponse (`Response`)

requestmethodfinalallwillback `Response` object `Promise`。

**property:**

- `statusCode: number`: HTTP state (e.g., 200, 404)。
-   `statusMessage: string`: HTTP statemessage (e.g., "OK", "Not Found")。
- `headers: object`: response。
- `content: string`: response（forstring）。
- `contentType: string`: `Content-Type` responsevalue。
- `size: number`: responselargesmall（section）。

**method:**

- `json(): Promise<any>`: willresponseparsefor JSON object。
- `text(): Promise<string>`: willresponsefortextget（and `content` propertysimilar）。
- `bodyAsBase64(): Promise<string>`: get Base64 encoderesponse。
- `isSuccessful(): boolean`: checkstateyesnoin 200-299 inner。

**: startcustom GET request**
```typescript
async function okHttpGetExample() {
    const client = OkHttp.newClient();
    try {
        const request = client.newRequest()
            .url("https://httpbin.org/get")
            .header("X-API-Key", "my-secret-key")
            .build();

        const response = await client.execute(request);

        if (response.isSuccessful()) {
            const data = response.json();
            console.log(`Response Headers: ${JSON.stringify(data.headers)}`);
            complete({ success: true, message: "OkHttp GET requestsuccess。" });
        } else {
complete({ success: false, message: `request failed，state: ${response.statusCode}` });
        }
    } catch (error) {
        complete({ success: false, message: `requestoutwrong: ${error.message}` });
    }
}
```

**: POST JSON datacustom**
```typescript
async function okHttpPostExample() {
// createcustomconfiguration
    const client = OkHttp.newBuilder()
.connectTimeout(5000) // 5timeout
.readTimeout(10000) // 10timeout
        .build();

    try {
        const payload = { user: "test", score: 100 };
        const response = await client.post("https://httpbin.org/post", payload);
        const data = response.json();
        
console.log(`serviceto JSON: ${data.data}`);
        complete({ success: true, message: "OkHttp POST requestsuccess。" });

    } catch (error) {
        complete({ success: false, message: `requestoutwrong: ${error.message}` });
    }
}
``` 