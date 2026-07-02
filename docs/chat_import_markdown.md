
documentintroduction Operit appsupportnew Markdown formatchatimport。

> **note**：Operit usingsimplebased on HTML parsemode。**each Markdown filepairindependentchat**。notagainsupportinsimplefilemediumusing `---` manychat。


newformatusingsimplesimplekeyvaluepairstoragedata，noneneedcomplexcomplex JSON。

- ✅ **simplesimpleeasy**：using `key=value` format，supportsimple
- ✅ **largemissing**：onlyneedwantinformation，otherautodone
- ✅ ****：based onmessage，contentmore
- ✅ **support**：via Zip compresssupportimport/export


each `.md` filechat。

```markdown
<!-- chat-info: title=Ichat -->


<!-- msg: user -->
## 👤 User

you

<!-- msg: ai, model=gpt-4 -->
## 🤖 Assistant

you！
```



fileincluding `chat-info` 。

**format**：
```html
<!-- chat-info: key=value, key=value -->
```

**supportfield**（optional）：
| field | description | missingvalue |
|------|------|--------|
| `title` | chattitle | "Imported from Markdown" |
| `created` | createwhenbetween | currentimportwhenbetween |
| `id` | identify | autodone UUID |
| `group` | name | "from Markdown import" |

```markdown
<!-- chat-info: title=Python , group= -->
```


eachitemmessagewith `msg` on。

**format**：
```html
<!-- msg: role, key=value... -->
```

**supportsimple**：
canwithrole，noneneed `role=` front。
- `<!-- msg: user -->` etc.at `<!-- msg: role=user -->`
- `<!-- msg: ai -->` etc.at `<!-- msg: role=ai -->`

**supportfield**：
| field | description | missingvalue |
|------|------|--------|
| `role` | role (user/ai) | user |
| `model` | modelname | markdown |
| `timestamp` | whenbetween | autodone |

```markdown
<!-- msg: user -->
<!-- msg: ai, model=gpt-4 -->
<!-- msg: user, timestamp=1700000000000 -->
```

### 3. messagecontent

in `msg` backcontenti.e.formessagecorrect。
ifinback `## User` or `## Assistant` title，importwhenwillautoignorethis（for）。


Operit supportvia **Zip compress** manychat。

### export
whenexportmanychatfor Markdown formatwhen，systemwilldone `.zip` file。
- compressinnerincludingmany `.md` file。
- each `.md` filepairchat，fileforchattitle。

### import
youcanwithwillmanyup Markdown filedone `.zip` fileintonextimport。
- systemwillautodecompressinner `.md` file。
- eachfilewillbyimportforindependentchat。


**A:** **notagainsupport**。willeachchatsaveforsimple `.md` file。ifinsimplefilemediumusing `---`，itwillbyforcorrectcontentpartial。

**A:** canwith。onlyneedcorrectfileextensionfor `.md`，andincluding `<!-- msg: ... -->` i.e.can。

**A:** check：
1. fileyesnoincluding `<!-- msg: ... -->` 。
2. ifyes Zip ，correctinsideincludingyes `.md` file。
