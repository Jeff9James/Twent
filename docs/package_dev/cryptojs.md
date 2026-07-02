# API document: `cryptojs.d.ts`

documentdetailedintroduction `cryptojs.d.ts` filemedium API。it [CryptoJS](https://cryptojs.gitbook.io/docs/) ，viaactuallynow，used forinscriptmediumencrypt。


encryptfeatureallviaglobal `CryptoJS` object。actuallynowyesforneed，cancanand CryptoJS inforupdifferent。

- **`CryptoJS.MD5`**: MD5 hashvalue。
- **`CryptoJS.AES.decrypt`**: using AES decryptdata。
-   **`CryptoJS.enc`**: processencodeformatconvert。

---


### `CryptoJS.MD5(message: string): WordArray`

inputstring MD5 hashvalue。

- **`message`**: needwanthashstring。
- **backvalue**: back `WordArray` object，youcanwithits `.toString()` methodgetintoformathashstring。


```typescript
const message = "Hello, World!";
const hash = CryptoJS.MD5(message);
const hashString = hash.toString(); // e.g., "65a8e27d8879283831b664bd8b7f0ad4"
console.log(`MD5 Hash: ${hashString}`);
```

### `CryptoJS.AES.decrypt(ciphertext: string, key: any, cfg?: any): WordArray`

using AES intodecrypt。thisfunctionconcretefor（itsyes `key` and `cfg` parameters）andactuallynowrelated。

- **`ciphertext`**: needwantdecryptstring。
-   **`key`**: decryptkey。
- **`cfg`**: configurationobject，cancanincludingmode（mode）、（padding）etc.information。
- **backvalue**: back `WordArray` object，decryptbacklight。youneedwant `.toString(CryptoJS.enc.Utf8)` getcan UTF-8 string。

** (atitemmedium):**

```typescript
// falseyesfrom API getencryptdata
const encryptedData = "U2FsdGVkX1...encrypted..."; 
const timestamp = "1678886400"; // key
const secret = "my-secret-phrase"; // configurationparameters

// decrypt
const decrypted = CryptoJS.AES.decrypt(encryptedData, timestamp, { iv: secret });

// willdecryptback WordArray convertfor Utf8 string
const plaintext = decrypted.toString(CryptoJS.enc.Utf8);
console.log(`Decrypted Text: ${plaintext}`);
```

### `CryptoJS.enc`

used forprocessdifferentencodeformatobject。

- **`CryptoJS.enc.Hex.parse(hexStr: string): WordArray`**: willintostringparsedone `WordArray` object。
- **`CryptoJS.enc.Utf8`**: ，used forin `.toString()` methodmediumoutputencodefor UTF-8。

### `WordArray` interface

yesencrypt（e.g. `MD5` and `AES.decrypt`）backresultobjecttype。

- **`toString(encoding?: any): string`**: yesitsmostimportantmethod，used forwillinternalsectionarrayconvertforstring。
- ifnot `encoding`，throughdefaultoutputforintostring。
- if `CryptoJS.enc.Utf8`，outputfor UTF-8 encodestring。