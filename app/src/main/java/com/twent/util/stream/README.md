
`Stream` yes Kotlin Flow levelasynchronousdatastreamprocess。itinsimple、largeeasyatusingAPI，used forcreate、convertandasynchronousdata。noneyesprocessuserinput、responsealsoyescomplexcomplexdata，`Stream` allcanresolve。

documentwillforall，fromtothrough `Stream` eachitemfeature。


- **`Stream<T>`**: yes，"cold"asynchronousdata。onlywhenin（Collector）when，`Stream` onlywillstartitscodeconcurrency。
- **`SharedStream<T>`**: type"hot"stream，similarat `SharedFlow`。itcanwithinmanybetweendata。i.e.，italsocanwithstate。
- **`StateStream<T>`**: typespecial"hot"stream，similarat `StateFlow`。ityescurrentvalue，andnewwilli.e.tolatestvalue。

---


### 1. create Stream

`Stream` manytypecreatedatastream。

**fromnowdatacreate：**

```kotlin
// fromsimplevaluecreate
val singleValueStream = streamOf("Hello, Stream!")

// frommanyvaluecreate
val multiValueStream = streamOf(1, 2, 3, 4, 5)

// fromsetcreate
val list = listOf("A", "B", "C")
val streamFromList = list.asStream()

// fromcreate
val streamFromSequence = generateSequence(0) { it + 1 }.asStream()
```

**usingbuildercreate：**

`stream { ... }` builderyesmostuniversalandlargecreate，canwithinitsmediumasynchronous。

```kotlin
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

// createeachnext Stream
val counterStream = stream<Int> {
    var count = 0
    while (true) {
        emit(count++)
        delay(1.seconds)
    }
}
```

**usingpresetbuilder：**

```kotlin
// create Stream
val rangeStream = rangeStream(start = 1, count = 5) // will 1, 2, 3, 4, 5

// createperscheduledbetweenbetween Stream
val intervalStream = intervalStream(period = 2.seconds) // each2 0, 1, 2, ...
```


create `Stream`，justcanwithusing `collect` it。

```kotlin
suspend fun main() {
    rangeStream(1, 3)
        .collect { number ->
            println("Received: $number")
        }
    // output:
    // Received: 1
    // Received: 2
    // Received: 3
}
```

incoroutinescopemedium，canwithusing `launchIn` start `Stream` ，noneneedmanual `Job`。

```kotlin
// in ViewModel  CoroutineScope mediumstart
counterStream.launchIn(viewModelScope) { count ->
    // update UI
    _uiState.value = "Current count: $count"
}
```


Stream willstringconvertforstreamextensionfunction：

```kotlin
// willstringconvertforstream
val text = "Hello, Stream!"
val charStream = text.stream()

// stream
charStream.collect { c ->
print(c) // output: Hello, Stream!
}
```

convertprocessneedwanttext，itsinactuallynow Markdown parse、modeortextprocessstreamwhen。

```kotlin
// streamconvertactuallynow
fun String.stream(): Stream<Char> {
    return stream {
        for (c in this@stream) {
            emit(c)
        }
    }
}
```

> **note**：in MarkdownProcessor relatedcodemedium，cancanwillto `toCharStream()` method，itand `stream()` methodfeaturesame，onlyyesdifferent。

---


yes `Stream` feature，itcanwithpairdatastreamintoeachtypeconvertand。


- `lock()`: lockstream，pausenewdata，sendcanwithcontinuesend（datawillbycache）
- `unlock()`: unlockstream，resumedata，persendlockduringcachedata
- `clearBuffer()`: clearnulllockduringcachedata
- `isLocked`: checkstreamyesnoplaceatlockstate
- `bufferedCount`: currentcache

```kotlin
// usinglockfeaturedatastream
val stream = intervalStream(100.milliseconds)

// inwhenlockstream，backdatawillbycache
stream.lock()

// checklockstateandbufferdata
println("streamlocked: ${stream.isLocked}")
println("bufferitem: ${stream.bufferedCount}")

// inneedwantwhenunlockstream，beforecachedatawillpersend
stream.unlock()

// canwithselectinunlockfrontclearnullbufferdata
stream.clearBuffer()
```


- `map { ... }`: willeachconvertfornew。
- `flatMap { ... }`: willeachconvertfornew `Stream`，thenwillnew `Stream` mergefor。

```kotlin
streamOf(1, 2, 3)
    .map { "Item #$it" } // Stream<String>
    .collect { println(it) } // output: Item #1, Item #2, Item #3

streamOf("A", "B")
    .flatMap { letter ->
        streamOf("${letter}1", "${letter}2")
    }
    .collect { println(it) } // output: A1, A2, B1, B2
```


- `filter { ... }`: onlyfullitemitem。
- `take(n)`: onlyfront `n` 。
- `drop(n)`: front `n` 。
- `distinctUntilChanged()`: repeat。

```kotlin
streamOf(1, 2, 2, 3, 3, 3, 4, 3)
    .distinctUntilChanged()
    .collect { print("$it ") } // output: 1 2 3 4 3
```


- `merge(other)`: will `Stream` merge，notconfirm。
- `concatWith(other)`: `Stream`，currentdonebackagainstart。
- `combine(other) { a, b -> ... }`: will `Stream` latestvalueinstart。

```kotlin
val streamA = streamOf("A", "B").onEach { delay(100) }
val streamB = streamOf(1, 2).onEach { delay(150) }

streamA.combine(streamB) { letter, number -> "$letter$number" }
    .collect { println(it) }
// cancanoutput: A1, B1, B2
```


- `onEach { ... }`: paireach，not，used fordebugor。
- `chunked(size)`: willstreammediumperlargesmallblock。
- `throttleFirst(duration)`: inscheduledbetweeninneronly。
- `timeout(duration)`: ifinscheduledbetweeninnernew，out `TimeoutException`。

```kotlin
streamOf(1, 2, 3, 4, 5, 6, 7)
    .chunked(3)
    .collect { group ->
        println("Chunk: $group")
    }
// output:
// Chunk: [1, 2, 3]
// Chunk: [4, 5, 6]
// Chunk: [7]
```

### errorprocess

- `catch { e -> ... }`: up `Stream` mediumexception。
- `finally { ... }`: in `Stream` doneorbycancelwhenaction。

```kotlin
stream<Int> {
    emit(1)
    emit(2)
    throw IllegalStateException("Something went wrong")
    }
.catch { error ->
    println("Caught error: ${error.message}")
    }
.collect {
    println("Received: $it")
}
// output:
// Received: 1
// Received: 2
// Caught error: Something went wrong
```

---


hotstreamused forinmanyobserverbetweendataorappstate。

- `MutableSharedStream<T>`: mutablestream，used formanualevent。
- `MutableStateStream<T>`: mutablestatestream，used forandupdatestate。

**app：in ViewModel medium UI stateandevent**

```kotlin
class MyViewModel : ViewModel() {
// used fornextevent，e.g.Toastor
    private val _events = MutableSharedStream<String>()
    val events: SharedStream<String> = _events

// used forUIstate
    private val _uiState = MutableStateStream("Initial State")
    val uiState: StateStream<String> = _uiState

    fun performAction() {
        viewModelScope.launch {
            // updatestate
            _uiState.value = "Loading..."
            delay(1000)

// success
            _uiState.value = "Action Successful"
// nextevent
            _events.emit("Show success toast")
        }
    }
    }
```


canwithusing `shareIn` and `stateIn` willcoldstreamconvertforhotstream。

-   `share(scope, ...)`: willcoldstreamconvertfor `SharedStream`。
-   `state(scope, ...)`: willcoldstreamconvertfor `StateStream`。

```kotlin
val coldStream = intervalStream(1.seconds)

// convertforin viewModelScope medium SharedStream
val shared = coldStream.share(viewModelScope, replay = 1)

// convertforin viewModelScope mediumstate StateStream
val state = coldStream.state(viewModelScope, initialValue = -1L)
```

---


yes `Stream` largefeature，willstream (`Stream<Char>`) based oncomplexcomplexmodedonemanystream。inparseendtext、processprotocolorneedwantfromoriginalsectionstreammediuminformationmedium。


- **`StreamPlugin`**: plugin，e.g.identifyandprocessstreammediummode。pluginwillaccording tostateprocessinput。
- **`PluginState`**: pluginstate，includingtypestate：
- `IDLE`: pluginplaceatidlestate，waitmodestart。
- `TRYING`: pluginalreadyviatomodestartpartial，currentlyverifycomplete。
- `PROCESSING`: pluginalreadyconfirmcomplete，currentlyprocesstocontent。
- **`splitBy(plugins)`**: `Stream<Char>` ，itplugin，according topluginresultwillstream。
- **`StreamGroup`**: `splitBy` outputresult，itincludingtag（toplugin）and `Stream`（tocontent）。notbyplugintextwillintotagfor `null` default。
- **`kmpPattern` DSL**: used forinpluginmediummode，itslevelbased onhighKMP。


`Stream` built-inplugin `StreamXmlPlugin` used foridentify XML/HTML tag。downe.g.itincludingtextandXMLstream。

```kotlin
// streamincludingfronttext、XMLblockandtext
val mixedContentStream = "Some leading text<item>Content</item>Some trailing text".asCharStream()

val plugins = listOf(StreamXmlPlugin())

mixedContentStream.splitBy(plugins)
    .collect { group ->
        val groupType = when (group.tag) {
            is StreamXmlPlugin -> "XML"
null -> "Text" // tagfornulldefaulttext
        }
print("now '$groupType': ")
        
        val content = StringBuilder()
        group.stream.collect { content.append(it) }
        
        println(content.toString())
}

// output:
// now 'Text': Some leading text
// now 'XML': <item>Content</item>
// now 'Text': Some trailing text
```
*note：`StreamXmlPlugin` yesplugin，used for `splitBy` capability。itwillwillfromstarttagtopairendendtagcontent（includinginternalitsittag）forsimple，andnotsupporttruecorrect XML parse。pairatcomplexcomplex XML process，needwantusingmore。*


falseIstream，formatfor `[KEY1:VALUE1][KEY2:VALUE2]...`，Iitparseout。

**1. Icustomplugin**

```kotlin
private const val GROUP_KEY = 1
private const val GROUP_VALUE = 2

class KeyValuePlugin : StreamPlugin {
    override var state: PluginState = PluginState.IDLE
        private set
        
    private var matcher: StreamKmpGraph

    init {
        matcher = StreamKmpGraphBuilder().build(kmpPattern {
            char('[')
            group(GROUP_KEY) { greedyStar { noneOf(':') } }
            char(':')
            group(GROUP_VALUE) { greedyStar { noneOf(']') } }
            char(']')
        })
        reset()
    }

    override fun processChar(c: Char): Boolean {
        when (val result = matcher.processChar(c)) {
            is StreamKmpMatchResult.Match -> {
// finishall，forIDLEstate
                state = PluginState.IDLE
                matcher.reset()
                return true
            }
            is StreamKmpMatchResult.InProgress -> {
// currentlymedium
                state = if (result.isMatchStarted) PluginState.PROCESSING else PluginState.TRYING
                return true
            }
            is StreamKmpMatchResult.NoMatch -> {
// failed，state
                if (state != PluginState.IDLE) {
                    state = PluginState.IDLE
                    matcher.reset()
                }
                return false
            }
        }
    }

    override fun reset() {
        matcher.reset()
        state = PluginState.IDLE
    }
    
    override fun initPlugin(): Boolean {
        reset()
        return true
    }
    
    override fun destroy() {
// cleanup
    }
}
``` 

**2. using `kmpPattern` DSL**

`kmpPattern` DSL yes。

- `char('[')`: simple `[`。
- `group(ID) { ... }`: 。tocontentcanwithviaIDget。
- `greedyStar { ... }`: 。itwillcancanmanyfullinternalitemitem。
- `noneOf(':')`: notyes `:` 。

**3. usingpluginstream**

plugin，usingitjustandusingbuilt-inpluginsimplesimple。`splitBy` willprocessstateconvertand。

largemodesystem，end `Stream` asynchronousprocesscapability，forprocesscomplexcomplex、datastreamlarge。

---


yes `Stream` largefeature，itwillstream (`Stream<Char>`) based oncomplexcomplexmode，donemanystream。inparseendtext（e.g.Markdown、XML）、processprotocolorneedwantfromoriginalsectionstreammediuminformationmedium。


- **`Stream<Char>.splitBy(plugins)`**: yes。it `StreamPlugin` list，according toplugin，willinput `Stream<Char>` done `Stream<StreamGroup<StreamPlugin?>>`。
- **`StreamPlugin`**: pluginyesactuallynowmodeidentify。itupyesstate，via `processChar(c: Char, atStartOfLine: Boolean)` methodprocessstreammediumeach。
- `atStartOfLine` parameterspairatparsepair（e.g.Markdowntitleandlist）offimportant。
- plugininternaltypestate (`PluginState`):
- `IDLE`: idlestate，waitmodestart。
- `TRYING`: alreadyviatomodestartpartial，currentlyverifycomplete。ifbacknot，pluginwill。
- `PROCESSING`: alreadyconfirmcomplete，currentlyprocesstocontent，untilmodeendend。
- **`StreamGroup<TAG>`**: `splitBy` outputsimple。itincluding `tag`（successplugininstance，ifyesnotatplugindefaulttext，for `null`）and `stream: Stream<String>`。note，streamtypeyes `Stream<String>`，itperblockbyplugin。


completeMarkdownplugin。downwille.g.itbuildhighcanstreamMarkdownparse，correctyesmedium `StreamMarkdownRenderer` component。


Markdownend（e.g.，listitemcanwithincludingtext）。mostprocessyesstepinto：
1. **blocklevelparse**：first，usingblocklevelplugin（e.g.title、list、codeblock）Markdowntext。
2. **innerparse**：then，paireachblocklevelcontent，againnextusinginnerplugin（e.g.、、link）into。

#### 2. getpresetplugin

forusing，`MarkdownProcessor.kt` presetpluginlist。

```kotlin
// getblocklevelplugin
val blockPlugins = NestedMarkdownProcessor.getBlockPlugins()

// getinnerplugin
val inlinePlugins = NestedMarkdownProcessor.getInlinePlugins()
```

> **important**：pluginoffimportant！pairat（e.g. `**` used for，`*` used for），willmorelongplugininfront，withcorrect `**text**` bycorrectparsefor，notyes。`getInlinePlugins()` alreadyviaprocesscorrect。


downcodee.g.actuallynowstreamparseandUImodelbuild：

```kotlin
// false markdownStream: Stream<Char> yesinputMarkdownstream
// nodes yesUIstatelist (e.g., mutableStateListOf<MarkdownNode>())

// 1. blocklevelparse
markdownStream.splitBy(blockPlugins).collect { blockGroup ->
// according topluginconfirmblocktype
    val blockType = NestedMarkdownProcessor.getTypeForPlugin(blockGroup.tag)
    
// fornewblockcreateUInode
    val node = MarkdownNode(type = blockType, content = "", children = mutableListOf())
val nodeIndex = nodes.add(node) // addtoUIlistget

    val isInlineContainer = blockType != MarkdownProcessorType.CODE_BLOCK
    val contentBuilder = StringBuilder()

// blockcontent
    blockGroup.stream.collect { contentChunk ->
// streamupdateUInodecontent，actuallynow""
        nodes[nodeIndex] = nodes[nodeIndex].copy(content = nodes[nodeIndex].content + contentChunk)
        contentBuilder.append(contentChunk)
    }

    val blockContent = contentBuilder.toString()

// 2. ifblockcanwithincludinginner，intoinnerparse
    if (isInlineContainer && blockContent.isNotEmpty()) {
        val inlineChildren = mutableListOf<MarkdownNode>()
        
// willblockcontentconvertforstreamwithagainnext
val charStream = blockContent.toCharStream() // using String.toCharStream() extensionfunction，etc.at String.stream()

        charStream.splitBy(inlinePlugins).collect { inlineGroup ->
            val inlineType = NestedMarkdownProcessor.getTypeForPlugin(inlineGroup.tag)
val inlineContent = inlineGroup.stream.collectToString() // function
            
            if (inlineContent.isNotEmpty()) {
                inlineChildren.add(MarkdownNode(type = inlineType, content = inlineContent))
            }
        }
        
// innerparsedoneback，parseoutnodeupdateUInode
        if (inlineChildren.isNotEmpty()) {
            nodes[nodeIndex] = nodes[nodeIndex].copy(children = inlineChildren)
        }
    }
}
```

finish `splitBy` capability，actuallynowcomplexcomplextextstreamparse。


withdownyes `com.twent.util.stream.plugins` mediumwantMarkdownplugin：

| pluginclass | feature | wantparameters |
| :--- | :--- | :--- |
| `StreamMarkdownHeaderPlugin` | identifyATXtitle (`# ...`) | `includeMarker: Boolean` - yesnoincluding`#` |
| `StreamMarkdownFencedCodeBlockPlugin` | identifycodeblock (```...```) | `includeFences: Boolean` - yesnoincluding ``` |
| `StreamMarkdownBlockQuotePlugin` | identifyreferenceblock (`> ...`) | `includeMarker: Boolean` - yesnoincluding `>` |
| `StreamMarkdownOrderedListPlugin` | identifylist (`1. ...`) | `includeMarker: Boolean` - yesnoincluding `1.` |
| `StreamMarkdownUnorderedListPlugin`| identifynonelist (`- ...` or `* ...`) | `includeMarker: Boolean` - yesnoincluding `-` |
| `StreamMarkdownHorizontalRulePlugin`| identify (`---`, `***`) | `includeMarker: Boolean` - yesnoincluding |
| `StreamMarkdownBoldPlugin` | identify (`**...**`) | `includeAsterisks: Boolean` - yesnoincluding `**` |
| `StreamMarkdownItalicPlugin` | identify (`*...*`) | `includeAsterisks: Boolean` - yesnoincluding `*` |
| `StreamMarkdownInlineCodePlugin` | identifyinnercode (`` `...` ``) | `includeTicks: Boolean` - yesnoincluding `` ` `` |
| `StreamMarkdownLinkPlugin` | identifylink (`[text](url)`) | `includeDelimiters: Boolean` - yesnoincluding `[]()` |
| `StreamMarkdownImagePlugin` | identifyimage (`![alt](url)`) | `includeDelimiters: Boolean` - yesnoincluding `![]()` |
| `StreamMarkdownStrikethroughPlugin`| identifydelete (`~~...~~`) | `includeDelimiters: Boolean` - yesnoincluding `~~` |
| `StreamMarkdownUnderlinePlugin` | identifydown (`__...__`) | `includeDelimiters: Boolean` - yesnoincluding `__` |

---


`Stream` and Kotlin Flow noneconvert。

- `Flow<T>.asStream()`: will `Flow` convertfor `Stream`。
- `Stream<T>.asFlow()`: will `Stream` convertfor `Flow`。

canwithinnowitemmediumstep `Stream`，orinneedwantwhen `Flow` systemmediumfeature。

---


- **coldstream vs hotstream**: pairshort、nextdataconvertusingcoldstream（normal `Stream`）。pairatneedwantinmanydata（e.g.configuration、userstate）orevent，usinghotstream（`SharedStream`, `StateStream`）。
- **exceptionprocess**: startdatastreammediumcancanoutnowexception，using `catch` processit，app。
- **lifecycle**: in Android etc.lifecyclecomponentmedium，using `viewModelScope` or `lifecycleScope` end `launchIn` autostream，memory。
- ** `onEach` debug**: whenstreamfornotwhen，`onEach { ... }` yesdebugtool，canwithinnotstreamdowneachsegmentdata。

can `Stream` largefeature！