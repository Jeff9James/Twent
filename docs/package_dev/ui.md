# API document: `ui.d.ts`

documentdetailedintroduction `ui.d.ts` filemedium API，yesinto UI autoscript。itcheckcontentanduserlargefeature。


UI auto API wantbypartialdone：

1. **`Tools.UI` nullbetween**: used for UI （e.g.、、inputtext）globalfunction。
2. **`UINode` class**: featureitslargeclass，itwillup UI donesimilar Web DOM nodepair​​，youproperty、iteration UI treewithandpair。

---


functionandcapability。

-   `getPageInfo(): Promise<UIPageResultData>`:
getcurrentcomplete UI endfastaccording。yeslargemany UI autotaskstart。backdatacanwithby `UINode.fromPageInfo()` `UINode` tree。

-   `tap(x: number, y: number): Promise<UIActionResultData>`:
in `(x, y)` placenext。

-   `swipe(startX: number, startY: number, endX: number, endY: number): Promise<UIActionResultData>`:
nextfrom `(startX, startY)` to `(endX, endY)` 。

-   `clickElement(...)`:
、function，used for。youcanwithviamanytype：
- `clickElement({ resourceId?: '...', text?: '...', ... })`: viaincludingmanypropertyobjectcorrect。
- `clickElement('com.app:id/button')`: via `resourceId` 。
- `clickElement('com.app:id/button', 2)`: `resourceId` 3 (from0start)。

-   `setText(text: string): Promise<UIActionResultData>`:
incurrentinputmediuminputtext。

-   `pressKey(keyCode: string): Promise<UIActionResultData>`:
perdownorperkey，e.g. `'BACK'`, `'HOME'`, `'ENTER'`。

---


`UINode` yes UI automediummost、mostlargetool。itwillfrom `getPageInfo()` getoriginal UI dataconvertdoneeasyattreeobjectmodel。

**get `UINode` instancewant:**

```typescript
// getcurrent UINode node
const page = await UINode.getCurrentPage();
```


- `className: string`: class (e.g., `'android.widget.TextView'`)。
- `text: string`: textcontent。
- `contentDesc: string`: “contentdescription”，used fornonetextper。
- `resourceId: string`: ID。
- `bounds: string`: inup (e.g., `'[0,100][200,300]'`)。
- `isClickable: boolean`: yesnocan。
- `children: UINode[]`: includingnode `UINode` array。
- `parent: UINode`: `UINode` node。
- `centerPoint: { x: number, y: number }`: according to `bounds` outmedium。



-   `find(criteria: object | function): UINode | undefined`:
****fullitemitembacknode。
-   `findAll(criteria: object | function): UINode[]`:
****fullitemitembacknode。

- **method ():**
- `findByText(text: string, options?: ...)`: viatextcontent。
- `findById(id: string, options?: ...)`: via `resourceId` (mostrecommended，most)。
- `findByClass(className: string, options?: ...)`: viaclass。
- `findByContentDesc(description: string, options?: ...)`: viacontentdescription。
- `findAllBy...`: andupmethodpair，backitemarray。


-   `click(): Promise<UIActionResultData>`:
thisnode。itwillautomedium `tap` 。

-   `setText(text: string): Promise<UIActionResultData>`:
inthisnodeupinputtext（onlywhenthisnodeyesinputwhenvalid）。

-   `wait(ms?: number): Promise<UINode>`:
wait，then**newget** UI endbacknew `UINode`。pairatwaitordone。

-   `clickAndWait(ms?: number): Promise<UINode>`:
： `click()` currentnode，then `wait()`。yesprocessbackorcontentupdate**yellow**。

#### staticmethod

-   `UINode.getCurrentPage(): Promise<UINode>`:
staticmethod，getcurrent `UINode`。whenat `Tools.UI.getPageInfo()` and `UINode.fromPageInfo()` end。

-   `UINode.fromPageInfo(pageInfo: UIPageResultData): UINode`:
    will `getPageInfo` backoriginaldataconvertfor `UINode` object。

**: per**
```typescript
async function findAndClick() {
    try {
        const page = await UINode.getCurrentPage();
        
// using ID
        let loginButton = page.findById("com.example.app:id/login_button");

// if ID notto，viatext
        if (!loginButton) {
            loginButton = page.findByText("login");
        }

        if (loginButton) {
// per，wait 2 letnew
            const newPage = await loginButton.clickAndWait(2000);
            
// nowin newPage yesafternew UINode
console.log("successtonew。");
complete({ success: true, message: "success" });
        } else {
complete({ success: false, message: "nottologinper。" });
        }

    } catch (error) {
complete({ success: false, message: `UI failed: ${error.message}` });
    }
}
```
