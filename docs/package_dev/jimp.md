# API document: `jimp.d.ts`

documentdetailedintroduction `jimp.d.ts` filemedium API。it [Jimp](https://github.com/oliver-moran/jimp) graphprocess，viaactuallynow，inscriptmediumgraph。


graphprocessfeatureallviaglobal `Jimp` object。youcanwithit、create、andexportimage。yes `JimpWrapper` object，itbytomemorymediumgraphinstance。

- **`Jimp.read`**: from Base64 stringmediumgraph。
- **`Jimp.create`**: createnullwhitegraph。
- **`JimpWrapper`**: graphinstance，、done、getandexportetc.method。

---


### `Jimp.read(base64: string): Promise<JimpWrapper>`

from Base64 encodestringmediumasynchronousgraphdata，back `JimpWrapper` instance。

- **`base64`**: includinggraphdata Base64 string (not data URI front，e.g. `data:image/png;base64,`)。
- **backvalue**: `Promise`，successwhenparseforcan `JimpWrapper` object。

### `Jimp.create(w: number, h: number): Promise<JimpWrapper>`

createwideandhighnullwhite（throughyesblack）graph。

- **`w`**: graphwide（）。
- **`h`**: graphhigh（）。
- **backvalue**: `Promise`，successwhenparsefornew `JimpWrapper` object。

### `Jimp` constants

-   `Jimp.MIME_JPEG`: stringconstants `'image/jpeg'`。
-   `Jimp.MIME_PNG`: stringconstants `'image/png'`。

---


yesgraphinstance，inyouvia `Jimp.read` or `Jimp.create` itafter，justcanwithwithdownmethodinto。

### method

-   `crop(x: number, y: number, w: number, h: number): Promise<JimpWrapper>`:
graph。backnew、back `JimpWrapper` instance。
- `(x, y)`: leftup。
- `(w, h)`: wideandhigh。

-   `composite(src: JimpWrapper, x: number, y: number): Promise<this>`:
willimage (`src`) done（paste）tocurrentimageup。
- `src`: wantdone `JimpWrapper` graph。
- `(x, y)`: incurrentimageupstartpasteleftup。
- **backvalue**: back `this`，。

-   `getWidth(): Promise<number>`:
getgraphwide。

-   `getHeight(): Promise<number>`:
getgraphhigh。

-   `getBase64(mime: string): Promise<string>`:
willcurrentgraphencodefor Base64 string。
- `mime`: graph MIME type，using `Jimp.MIME_JPEG` or `Jimp.MIME_PNG`。

-   `release(): Promise<void>`:
**（important）** releaseandthisgraphinstanceofflevel。whenyoudonepair `JimpWrapper` objectback，thismethodwithmemory。

**: saveimage**
```typescript
async function cropImage() {
// false base64ImageString yes PNG image Base64 string
    const base64ImageString = "...";

    let image = null;
    let croppedImage = null;
    try {
        image = await Jimp.read(base64ImageString);
        
// from (10, 20) start， 100x150
        croppedImage = await image.crop(10, 20, 100, 150);
        
// getbackimage Base64
        const croppedBase64 = await croppedImage.getBase64(Jimp.MIME_PNG);
        
// canwithwill croppedBase64 file
        await Tools.Files.writeBinary("/sdcard/Pictures/cropped_image.png", croppedBase64);

complete({ success: true, message: "imagesuccess！" });

    } catch (error) {
        complete({ success: false, message: `imageprocessfailed: ${error.message}` });
    } finally {
// correctrelease Jimp objectmemory
        if (image) await image.release();
        if (croppedImage) await croppedImage.release();
    }
}
``` 