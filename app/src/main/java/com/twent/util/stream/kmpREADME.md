
`StreamKmpGraph` yesusing Kotlin high、canextensionstreammode。itend Knuth-Morris-Pratt (KMP) anditemitem，large DSL（）buildcomplexcomplexmode。thisused forneedwantprocessdatastreamactuallywhenidentifymode，simultaneouslysupportwithcontent。


* **streamprocess:** canprocessinput，processlargefileordatastream，memorylow。
* **itemitem:** notonlyonlyyes，alsosupport、、（and、or、）withandcustomassertion。
* **largeDSL:** 、simple DSL complexcomplexmode。
* **:** supportsimilarcorrect，canwithtostring。
* **:** internal KMP intofaststate，infinalwhenendcorrectlargefeature。

---


1. **`KmpCondition`**: itemiteminterface。ityesnofullitemitem。mediummanytypeactuallynow：
* `CharCondition`: simple。
* `CharRangeCondition`: inner。
* `CharSetCondition`: medium。
* `PredicateCondition`: usingcustom lambda into。
* `NotCondition`, `OrCondition`, `AndCondition`: used forpairotheritemiteminto。

2. **`KmpPattern`**: used forbuildmode DSL 。viait，youcanwitheachtypemethodcomplete。

3. **`StreamKmpGraph`**: by `KmpPattern` buildstate。itstream，ininternalaccording to KMP intostate。

4. **`StreamKmpMatchResult`**: `processChar` methodbacktype，eachstepprocessresult：
* `NoMatch`: currentnotmode，statealready。
* `InProgress`: currentyesinpartial。
* `Match`: currentdoneormanymode。`Match` objectincludinginformationandyesnoforcomplete。

---



using `kmpPattern` DSL canwithcreatemode。e.g.，string "abc":

```kotlin
import com.twent.util.stream.kmpPattern

val pattern = kmpPattern {
    literal("abc")
}
```


using `StreamKmpGraphBuilder` frommodebuildgraph，thenusing `processText` methodintextmediumitem。

```kotlin
import com.twent.util.stream.StreamKmpGraphBuilder

val builder = StreamKmpGraphBuilder()
val graph = builder.build(pattern)

val matches = graph.processText("ababcabc")
// matches willwillyes [5, 8]， "abc" in 5 and 8 placeendend。
println(matches)
```

---


DSL methodbuildcomplexcomplexmode。


```kotlin
kmpPattern {
// simple 'a'
    char('a')
    
// string "hello"
    literal("hello")
    
// 'a' to 'z' between
    range('a', 'z')
    
// 'a', 'e', 'i', 'o', 'u' medium
    anyOf('a', 'e', 'i', 'o', 'u')

// simple (through)
    any()
}
```


for，class。

```kotlin
kmpPattern {
digit() // [0-9]
letter() // [a-zA-Z]
letterOrDigit() // or
whitespace() // nullwhite (null, tab etc.)
}
```


canwithpairitemiteminto。

```kotlin
kmpPattern {
// noitemitem
notChar('a') // 'a'
noneOf('x', 'y', 'z') // x, y, z
notInRange('0', '9') //
notDigit() // etc.at notInRange('0', '9')
not(WHITESPACE) // non-nullwhite

// itemitem (DSL alsosupport `+` for OR and `*` for AND)
add(OrCondition(CharCondition('a'), CharCondition('b'))) // 'a' or 'b'
add(AndCondition(letter(), not(anyOf('x', 'y', 'z')))) // x,y,z
}
```

### 4. repeat

* `repeat(count) { ... }`: repeatmodenext。
* `greedyStar { ... }`: ""，nextormanynext。itwillcancanmany，notwill "" backmodenone。

```kotlin
// "aaa"
val pattern1 = kmpPattern {
    repeat(3) { char('a') }
}

// "b"、"bb"、"bbb" etc.many "b"，then "a"
// e.g.，canwith "bbba"
val pattern2 = kmpPattern {
    greedyStar { char('b') }
    char('a')
}
```


yes `StreamKmpGraph` feature。using `group(id) { ... }` ，`id` yesyou `Int` ID。successback，canwithaccording to ID content。

```kotlin
// "id:123"
val pattern = kmpPattern {
    literal("id:")
    group(1) {
        repeat(3) { digit() }
    }
}

val builder = StreamKmpGraphBuilder()
val graph = builder.build(pattern)

// usingstreamAPI
graph.reset()
graph.processChar('i')
graph.processChar('d')
graph.processChar(':')
graph.processChar('1')
graph.processChar('2')
val result = graph.processChar('3')

if (result is StreamKmpMatchResult.Match && result.isFullMatch) {
    val capturedNumber = result.groups[1] // "123"
    println("Captured: $capturedNumber")
}
```

canwith，pairatparseenddata。

```kotlin
// "(ax7)" "(ax7)" and "ax7"
val nestedGroupPattern = kmpPattern {
group(1) { // external
        char('(')
group(2) { // internal
            letter()
            digit()
        }
        char(')')
    }
}
val graph = StreamKmpGraphBuilder().build(nestedGroupPattern)
graph.reset()
graph.processChar('(')
graph.processChar('a')
graph.processChar('7')
val result = graph.processChar(')')

if (result is StreamKmpMatchResult.Match) {
    // result.groups[1]willyes"(a7)"
    // result.groups[2]willyes"a7"
    println("Group 1: ${result.groups[1]}, Group 2: ${result.groups[2]}")
}

```

---


pairatneedwantactuallywhenresponse，`processChar` yesmethod。itnextprocessi.e.backresult。


1. ****： `graph.reset()` clearnullstate。
2. **process**: inmediumwill `graph.processChar(c)`。
3.  **checkresult**:
* `InProgress`: currentlyin progress，continuedown。
* `Match`: tocomplete。youcanwithfromresultmedium。doneback，KMP failedfunctionwillautoprocess，i.e.startdownnext，noneneedmanual。
* `NoMatch`: currentfailednonetime，statealreadyauto。


falseIlogstream，formatfor `[LEVEL] message`，I `LEVEL` and `message`。

```kotlin
// mode: [ (LEVEL) ] (MESSAGE)
val logPattern = kmpPattern {
    char('[')
    group(1) {
// LEVEL: many
        greedyStar { letter() }
    }
    char(']')
    char(' ')
    group(2) {
// MESSAGE: to
        greedyStar { any() }
    }
}

val graph = StreamKmpGraphBuilder().build(logPattern)

fun processLogStream(stream: Sequence<Char>) {
    graph.reset()
    var potentialMatchBuffer = ""
    stream.forEach { char ->
// whenItoorstreamendendwhen，canwithrecognizeforlogitemendend
        if(char == '\n') {
            val result = graph.processText(potentialMatchBuffer)
// processTextnotback，insideneedwant
// forsimplesimplestart，Ifalseeachlogitemallyesindependentprocess
            potentialMatchBuffer = ""
            graph.reset()
        } else {
             potentialMatchBuffer += char
        }

        val result = graph.processChar(char)
        if (result is StreamKmpMatchResult.Match && result.isFullMatch) {
            val level = result.groups[1]
            val message = result.groups[2]
            println("Level: $level, Message: $message")
// instreammedium，backcancanneedwantoraccording tonext
            graph.reset()
        }
    }
}

val logStream = "[INFO] User logged in.\n[DEBUG] Cache cleared.\n".asSequence()
// processLogStream(logStream) // thisplaceneedwantaccording toconcrete
```
*note: upstreamprocessneedwantaccording toconcreteapp，e.g.e.g.itemmessageendend。*

---


`StreamKmpGraph` usingtypestrategywithcanandfeature：

1. **KMP state**: modefirstbycompiledone KMP state。statehigh，canwithfastpairstreamintostate，notneedwantcorrectintolargetime。
2. **nextcorrect**: when KMP statetofinalstate（`isFinal = true`）when，lightincompletealreadyviato。thiswhen，willwillinbuffermedium、cancantextsegment，andbyoriginal `KmpPattern` dynamicdone、etc.**correct**into。
3. ****: nextcorrectyesforcorrectdone****feature。from `MatchResult` mediumoutinformation，thento `StreamKmpMatchResult` mediumback。

type `StreamKmpGraph` KMP instreamprocessuphigh，againcancorrectlargefeature，yestypecanandresolve。
