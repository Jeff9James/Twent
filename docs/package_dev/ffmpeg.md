# API document: `ffmpeg.d.ts`

documentdetailedintroduction `ffmpeg.d.ts` filemedium API，this API inscriptmediumand [FFmpeg](https://ffmpeg.org/) manyprocesscapability。


FFmpeg relatedfeatureallinglobal `Tools.FFmpeg` nullbetweendown。interfaceyouoriginal FFmpeg command，also（e.g.videoconvert）simplefunction。

- **`Tools.FFmpeg.execute`**: complexcomplex FFmpeg commandstring。
- **`Tools.FFmpeg.convert`**: highlevelfunction，used forsimplevideoformatconverttask。
-   **`Tools.FFmpeg.info`**: get FFmpeg buildandconfigurationinformation。

thisouter，thisfilealsotype（e.g. `FFmpegVideoCodec`, `FFmpegResolution`），withmorecodeandtypesafe。

---


### `execute(command: string): Promise<FFmpegResultData>`

original FFmpeg commandstring。yesmostalsomostlowlevelmethod，youusing FFmpeg allfeature。

- **`command`**: wantcomplete FFmpeg commandstring，**excluding**on `ffmpeg` partial。
    -   **correct**: `-i input.mp4 -vcodec libx264 output.mp4`
    -   **error**: `ffmpeg -i input.mp4 -vcodec libx264 output.mp4`
- **backvalue**: `Promise`，successwhenparsefor `FFmpegResultData` object，itsmediumincludingdetailedinformation，e.g.back、outputlogetc.。


```typescript
// fromvideomediumforimage
const command = "-i /sdcard/Movies/input.mp4 -ss 00:00:05 -vframes 1 /sdcard/Pictures/output.jpg";
try {
    const result = await Tools.FFmpeg.execute(command);
    if (result.returnCode === 0) {
complete({ success: true, message: "success！" });
    } else {
        console.error(result.output);
complete({ success: false, message: "failed。" });
    }
} catch (error) {
complete({ success: false, message: ` FFmpeg commandoutwrong: ${error.message}` });
}
```

### `convert(inputPath: string, outputPath: string, options?: object): Promise<FFmpegResultData>`

used forsimplevideoconverttaskhighlevelfunction。youonlyneedinput/outputpathandconvertoptions，itwillautoforyoubuild FFmpeg command。

- **`inputPath`**: videofilecompletepath。
-   **`outputPath`**: convertbackoutputfilecompletepath。
- **`options`**: optionalobject，includingwithdownconvertparameters：
- `video_codec?: FFmpegVideoCodec`: videodecode，e.g. `'libx264'`。
- `audio_codec?: FFmpegAudioCodec`: audiodecode，e.g. `'aac'`。
- `resolution?: FFmpegResolution`: output，e.g. `'1280x720'`。
- `bitrate?: FFmpegBitrate`: video，e.g. `'2000k'`。
- **backvalue**: and `execute` methodsame，backincludingresult `Promise`。


```typescript
// willvideoconvertfor 720p，using H.264 encode
const input = "/sdcard/DCIM/camera/VID_20230101.mp4";
const output = "/sdcard/Movies/converted_video.mp4";

try {
    const result = await Tools.FFmpeg.convert(input, output, {
        resolution: '1280x720',
        video_codec: 'libx264',
        bitrate: '1500k'
    });
    if (result.returnCode === 0) {
        complete({ success: true, message: "videoconvertsuccess！" });
    } else {
        complete({ success: false, message: `convertfailed: ${result.output}` });
    }
} catch (error) {
    complete({ success: false, message: `convertwhenoutwrong: ${error.message}` });
}
```

### `info(): Promise<FFmpegResultData>`

getaboutcurrent FFmpeg version、buildconfigurationandsupportetc.information。

- **backvalue**: back `Promise`，parseforincluding FFmpeg information `FFmpegResultData` object。

---


forandtypesafe，`ffmpeg.d.ts` withdowntype：

- **`FFmpegVideoCodec`**: supportvideodecodestringtype。
    -   e.g.: `'libx264'`, `'libx265'`, `'mpeg4'`

- **`FFmpegAudioCodec`**: supportaudiodecodestringtype。
    -   e.g.: `'aac'`, `'mp3'`, `'opus'`

- **`FFmpegResolution`**: videoorcustomtemplatestring。
    -   e.g.: `'1920x1080'`, `'1280x720'`, `` `${number}x${number}` ``

- **`FFmpegBitrate`**: orcustomtemplatestring。
    -   e.g.: `'1000k'`, `'2M'` 