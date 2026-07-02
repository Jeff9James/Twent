
documentindeepparseitemmediumusinghighcan、based on KMP stream Markdown 。thisforneedwantactuallywhen、 Markdown content，e.g.largemodel（LLM）streamresponse，canactuallynow“”，simultaneouslyoutcanandlowmemory。


thisendmanytypeinto，itsinprocessdynamic Markdown datastreamwhen。


andnextdocumentintoparsedifferent，fromjustbased on`Stream<Char>`（stream）into。

- **process**：datawithsimplestream，parseactuallywhenprocess，noneneedwaitdocumentfinish。
- **lowmemory**：processlarge Markdown fileornonedatastream，becauseitnotneedwantwillallcontentcachetomemorymedium。
- **actuallywhen**：canwillparseandsynchronousinto，contenttoi.e.canshowinup，foruseri.e.when。


yes`StreamKmpGraph`，based on [Knuth-Morris-Pratt (KMP)](https://en.wikipedia.org/wiki/Knuth–Morris–Pratt_algorithm) modestate。

- **time**：andcorrectinfailedwhenneedwantlargetimedifferent，KMP failedfunctionintohighstate，parsecan。
- **whenbetweencomplexcomplex**：pairatlonginput，parsewhenbetweencomplexcomplexfor O(n)，correcti.e.inprocesslongtextwhenalsocanhigh。
- **large DSL**：via`kmpPattern`，canwithlightbuildcomplexcomplexhighmode，codecanandcan。


parsesystemyes`StreamPlugin`build。eachtype Markdown （e.g.title、codeblock、etc.）allbyactuallynowforindependentplugin。

- **off**：eachpluginonlyidentifyandprocesstype，clear。
- **highcanextension**：ifneedwantsupportnew Markdown （e.g.customchart），onlyneedactuallynownew`StreamPlugin`interfacewillitsaddtopluginlistmedium，noneneednowparse。
- **can**：plugincanwithbydonedifferentlist（e.g.，blocklevelpluginlistandinnerpluginlist），withdifferentparseneed。


forcorrectprocess Markdown （e.g.listmediumincludingtext），usingsegmentparsestrategy：

1. **blocklevelparse**：first，usingtitle、list、codeblocketc.blocklevelpluginwillstreamdonemanyindependentblock。
2. **innerparse**：then，paireachblockcontentstream，againusing、、linketc.innerpluginintonextandparse。

typestrategycorrecti.e.yescomplexcomplexformatalsocanbycorrectidentifyand。


in UI level，`StreamMarkdownRenderer` usingmanytypesegmentcorrectstream“”，i.e.datastreamveryfast。

- **update**：via`BatchNodeUpdater`，notwillineachnexttonewwhenalli.e.trigger UI ，yeswillshortwhenbetweeninnermanynextupdatemergefornext，largelargemissing（Recomposition）on。
- **state UI**： Jetpack Compose `SnapshotStateList`and`key`，only UI nodeonlywillbyupdate，actuallynowhigh。
- ****：newoutnownodewillwithshow，verify。


downgraphfromoriginalstreaminputtofinal UI completedataprocessstream。

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'background': '#f8fafc',
    'primaryColor': '#f1f5f9',
    'primaryTextColor': '#1e293b',
    'primaryBorderColor': '#475569',
    'lineColor': '#64748b',
    'secondaryColor': '#e2e8f0',
    'tertiaryColor': '#f1f5f9'
  },
  'flowchart': {
    'curve': 'basis',
    'padding': 25,
    'nodeSpacing': 35,
    'rankSpacing': 65,
    'diagramPadding': 25,
    'htmlLabels': true,
    'useMaxWidth': true
  }
}}%%

graph TD
A["streaminput"] --> DSL["KMP mode DSL
    (*text*, ##title##)"]
    
    DSL --> P["pluginlevel
(、title、code...)"]
    
P -->|compilefor| KMP["KMP state"]
    
A --> SP["streamprocess
    splitBy(plugin)"]
    
    KMP --> SP
    SP --> OUT["MarkdownNode tree
UI "]

    style A fill:#f97316,stroke:#ea580c,stroke-width:2px,color:#ffffff
    style DSL fill:#3b82f6,stroke:#2563eb,stroke-width:2px,color:#ffffff
    style P fill:#06b6d4,stroke:#0891b2,stroke-width:2px,color:#ffffff
    style KMP fill:#6366f1,stroke:#4338ca,stroke-width:3px,color:#ffffff
    style SP fill:#10b981,stroke:#059669,stroke-width:2px,color:#ffffff
    style OUT fill:#059669,stroke:#047857,stroke-width:3px,color:#ffffff
```


eachtype Markdown allvia `kmpPattern` DSL ：
```kotlin
// mode：*content*
kmpPattern {
    char('*')
    group(1) { greedyStar { noneOf('*') } }
    char('*')
}
```
modebycompiledonehigh `StreamKmpGraph` state，eachstateincluding：
- **KMP statenode**：based onfailedfunctionfaststate
- **segment**：KMP fast + correct

### 2. plugininitialize
each `StreamPlugin`（e.g. `BoldPlugin`, `HeaderPlugin`）all `StreamKmpGraph`，pluginperlevel（longmodeinfront，shortmodeinback）。


**segment：blocklevelparse**
```kotlin
charStream.splitBy(blockPlugins).collect { blockGroup ->
// eachallbyblocklevelpluginprocess
// KMP correct O(n) whenbetweencomplexcomplex，nonetime
}
```

**segment：innerparse**
```kotlin
blockGroup.stream.splitBy(inlinePlugins).collect { inlineGroup ->
// paireachblockcontentagainnextinto KMP mode
// actuallynowcorrectparse
}
```


pairateachinput `c`：
1. **state**：fromcurrentstatevia `c` todownstate
2. **failedprocess**：iffailed，using KMP failedfunctiontotimestate
3. ****：tofinalstatewhen，triggersegmentcorrect
4. **resultback**：back `Match`（）、`InProgress` or `NoMatch`

typeoffkey：
- **time**：KMP certificatewhenbetweencomplexcomplex，noneinputmanycomplexcomplex
- **actuallywhenprocess**：streami.e.process，noneneeddocument
- **correct**：endcorrectfeature，enddata

### 5. dataoutput
parseresultfinalbuilddone `MarkdownNode` treeend，supportactuallywhenstream UI ，actuallynowstream""。
