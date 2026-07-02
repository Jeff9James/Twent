
toolwhenbased onSTDIOMCPserviceandTCPbetween，letnone(FIFO)(e.g.Androidapp)canandMCPservicethrough。


- willSTDIOMCPservicetoTCPport
- supportconcurrency
- autorestartMCPinto
- processerrorandinto
- detailedlog

## install

```bash
cd bridge

# installdependent
npm install

# compileTypeScript
npm run build
```

## usingmethod


```bash
# usingdefaultconfigurationstart
npm start
```

willindefaultport8752upstart，to`../your-mcp-server.js`。


canwithviacommandparameterscustom：

```bash
# format
npm start -- [port] [command] [parameters...]

npm start -- 9000 python ../python_mcp_server.py

npm start -- 8752 java -jar ../java_mcp_server.jar
```

### incodemediumusing

alsocanwithinotherNode.jsappmediumusing：

```typescript
import McpBridge from './path/to/bridge';

const bridge = new McpBridge({
  port: 8752,
  host: '127.0.0.1',
  mcpCommand: 'node',
  mcpArgs: ['../your-mcp-server.js'],
  verbose: true
});

bridge.start();
```

## inTermuxmediumusing

inTermuxenvironmentmedium，canwithperwithdownstepsettings：

```bash
# installNode.js
pkg install nodejs

git clone <itemURL>
cd <itemdirectory>/bridge

# installdependent
npm install

# compile
npm run build

npm start -- 8752 node ../your-mcp-server.js
```


withdownyesAndroidtoMCPcode：

```kotlin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Socket
import org.json.JSONObject

class McpClient {
    private val host = "127.0.0.1"
    private val port = 8752
    
    suspend fun sendRequest(method: String, params: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        Socket(host, port).use { socket ->
            val input = BufferedReader(InputStreamReader(socket.getInputStream()))
            val output = PrintWriter(socket.getOutputStream(), true)
            
            // createJSONRPCrequest
            val requestId = System.currentTimeMillis().toString()
            val request = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", requestId)
                put("method", method)
                put("params", params)
            }
            
            // sendrequest
            output.println(request.toString())
            
// response
            val response = input.readLine()
            JSONObject(response)
        }
    }
}
```


- correctMCPserviceprogramalreadycorrectinstallcan
- whenandinternalstartusing，notwantto
- pairatenvironment，addauthenticateandencryptlevel
- inAndroidenvironmentmedium，correctappINTERNETpermission