# Nira
เบราว์เซอร์ Android ที่บล็อกโฆษณาและบันทึกวิดีโอได้ รองรับ Android 14 (API 34) ขึ้นไป (รุ่น 1.0.0 ใช้กับ Android 10-13 ได้)

- บล็อกโฆษณาด้วย `adblock-rust` ของ Brave บน Android WebView (`native/`, `shields/`) ไม่ใช่ fork ของแอป Brave
- หาและบันทึกวิดีโอด้วย yt-dlp + FFmpeg (`download/`)
- ฝังซับไตเติลในไฟล์วิดีโอ เลือกไทยก่อน แล้วอังกฤษ (`SubtitlePicker` ใน `download/Model.kt`)
- แปลซับอังกฤษเป็นไทยในเครื่องเมื่อวิดีโอไม่มีซับไทย (`translator/`, `download/Translator.kt`)
- เล่นต่อเมื่อออกจากแอปหรือปิดหน้าจอ (`play/`)
- ไม่มีโฆษณา ไม่มีตัวติดตาม ไม่ขอสิทธิ์ตำแหน่งหรือที่เก็บไฟล์ สิทธิ์ติดตั้งใช้กับรุ่นใหม่ของ Nira เองเท่านั้น (`update/AppUpdate.kt`)

การดูแลระยะยาวและการออกรุ่นใหม่: [MAINTAIN.md](MAINTAIN.md)

## สร้างและทดสอบ (Git Bash)
```bash
. /h/NiraBrowser/env.sh
bash native/build.sh                                     # เฉพาะเมื่อแก้ native/ หรือ filters/
bash translator/build.sh                                 # เฉพาะเมื่อแก้ translator/
python scripts/strings.py                                # หลังแก้ข้อความในไฟล์นี้
gradle.bat testDebugUnitTest assembleRelease
gradle.bat assembleDebug assembleDebugAndroidTest && bash scripts/phone-tests.sh
```
ทดสอบบน emulator Android 15 (`Nira15`)

`nira-release.jks` และ `keystore.properties` คือกุญแจเซ็นแอป สำรองไว้และอย่าเผยแพร่ ถ้าหายจะออกอัปเดตทับตัวเดิมไม่ได้

## สัญญาอนุญาต
GPL-3.0 (ดู LICENSE) เพราะรวม youtubedl-android ซึ่งเป็น GPL-3.0 ถ้าแจกแอปต้องเปิดซอร์สให้ผู้รับด้วย
ส่วนอื่น: adblock-rust และ adblock-resources (MPL-2.0), yt-dlp (Unlicense), FFmpeg (LGPL/GPL), EasyList (GPL-3/CC BY-SA), uBlock filters (GPL-3), slimt (GPL-2.0-or-later) และชุดแปลอังกฤษ-ไทยของ Mozilla (MPL-2.0)
