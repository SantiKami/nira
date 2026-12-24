import re,html
T='''
app_name|Nira|Nira
search_hint|Search or type an address|ค้นหาหรือพิมพ์ที่อยู่เว็บ
back|Back|ย้อนกลับ
forward|Forward|ไปข้างหน้า
reload|Reload|โหลดใหม่
stop|Stop|หยุดโหลด
home|Home|หน้าแรก
menu|Menu|เมนู
close|Close|ปิด
cancel|Cancel|ยกเลิก
done|Done|เสร็จ
delete|Delete|ลบ
remove|Remove|เอาออก
retry|Try again|ลองใหม่
share|Share|แชร์
pause|Pause|หยุดชั่วคราว
resume|Continue|ทำต่อ
play|Play|เล่น
open|Open|เปิด
clear|Clear|ล้าง
more|More|เพิ่มเติม
tabs|Tabs|แท็บ
tabs_n|%d tabs|%d แท็บ
new_tab|New tab|แท็บใหม่
close_all|Close all|ปิดทั้งหมด
close_tab|Close tab: %s|ปิดแท็บ: %s
downloads|Downloads|ดาวน์โหลด
library|Bookmarks and history|บุ๊กมาร์กและประวัติ
bookmarks|Bookmarks|บุ๊กมาร์ก
history|History|ประวัติ
settings|Settings|ตั้งค่า
bookmark_add|Bookmark|เพิ่มบุ๊กมาร์ก
bookmark_remove|Remove bookmark|เอาบุ๊กมาร์กออก
bookmark_added|Bookmarked|เพิ่มบุ๊กมาร์กแล้ว
find|Find in page|ค้นหาในหน้า
find_next|Next|ถัดไป
find_prev|Previous|ก่อนหน้า
desktop_site|Desktop site|เว็บแบบคอมพิวเตอร์
paste_link|Paste a video link|วางลิงก์วิดีโอ
paste_link_hint|Copied a link from another app? Save it here.|คัดลอกลิงก์มาจากแอปอื่น? บันทึกได้จากตรงนี้
paste_none|There is no link on the clipboard|ยังไม่มีลิงก์ในคลิปบอร์ด
shortcuts|Shortcuts|ทางลัด
recent|Recently saved|บันทึกล่าสุด
see_all|See all|ดูทั้งหมด
blocked_total|%s ads and trackers blocked|บล็อกโฆษณาและตัวติดตามแล้ว %s รายการ
allow_title|Let Nira keep itself up to date|ให้ Nira อัปเดตตัวเอง
allow_body|Turn on the switch on the next screen, once. After that new versions install by themselves.|เปิดสวิตช์ในหน้าถัดไปครั้งเดียว หลังจากนั้นรุ่นใหม่จะติดตั้งเอง
allow|Allow|อนุญาต
later|Not now|ไว้ทีหลัง
welcome_title|A browser that leaves you alone|เบราว์เซอร์ที่ไม่กวนใจ
welcome_body|No ads in the app, no location access, and it never installs other apps. Your history and downloads stay on this phone.|ไม่มีโฆษณาในแอป ไม่ขอตำแหน่ง และไม่ติดตั้งแอปอื่นให้ ประวัติและรายการดาวน์โหลดอยู่ในเครื่องนี้เท่านั้น
got_it|Got it|เข้าใจแล้ว
shields|Shields|เกราะป้องกัน
shields_on|Shields are up on this site|เกราะทำงานบนเว็บนี้
shields_off|Shields are down on this site|ปิดเกราะบนเว็บนี้อยู่
shields_all_off|Shields are off for every site|ปิดเกราะทุกเว็บอยู่
shields_help|If this page looks broken, turn shields off for this site and it will reload.|ถ้าหน้านี้แสดงผิดปกติ ลองปิดเกราะเฉพาะเว็บนี้ หน้าจะโหลดใหม่ให้
shields_count|%d blocked on this page|บล็อกในหน้านี้ %d รายการ
secure|The connection to this site is encrypted|การเชื่อมต่อกับเว็บนี้เข้ารหัสแล้ว
insecure|This connection is not encrypted. Don\\'t enter passwords here.|การเชื่อมต่อนี้ไม่ได้เข้ารหัส อย่ากรอกรหัสผ่านในหน้านี้
save_video|Save video|บันทึกวิดีโอ
save_audio|Save sound only|บันทึกเฉพาะเสียง
more_choices|More choices|ตัวเลือกเพิ่มเติม
looking|Finding the video…|กำลังหาวิดีโอ…
looking_first|The first time takes a little longer.|ครั้งแรกจะใช้เวลานานกว่าปกติเล็กน้อย
video|Video|วิดีโอ
audio|Audio|เสียง
files|Files|ไฟล์
all|All|ทั้งหมด
best_quality|Best available|ชัดที่สุดที่มี
audio_original|Original sound (M4A)|เสียงต้นฉบับ (M4A)
audio_mp3|MP3, plays everywhere|MP3 เล่นได้ทุกเครื่อง
about_size|about %s|ราว %s
size_unknown|size unknown|ไม่ทราบขนาด
download|Download|ดาวน์โหลด
download_n|Download %s|ดาวน์โหลด %s
several_found|%d videos found. Pick one.|พบ %d วิดีโอ เลือกที่ต้องการ
live_now|This is live now. Wait until it ends to save it.|กำลังถ่ายทอดสดอยู่ รอให้จบก่อนจึงบันทึกได้
download_started|Download started|เริ่มดาวน์โหลดแล้ว
rights_note|Save only what you have the right to keep.|บันทึกเฉพาะสิ่งที่คุณมีสิทธิ์เก็บไว้
state_queued|Waiting|รอคิว
state_paused|Paused|หยุดชั่วคราว
state_wifi|Waiting for Wi-Fi. Tap continue when connected.|รอ Wi-Fi เชื่อมต่อแล้วกดทำต่อ
finishing|Finishing the file…|กำลังรวมไฟล์…
preparing|Preparing…|กำลังเตรียม…
saved|Saved|บันทึกแล้ว
no_downloads|Nothing saved yet|ยังไม่มีไฟล์ที่บันทึก
no_downloads_hint|Open a page with a video and tap Save video, or paste a link.|เปิดหน้าที่มีวิดีโอแล้วแตะ บันทึกวิดีโอ หรือวางลิงก์
delete_title|Delete this download?|ลบรายการนี้ไหม?
delete_body|The file will be deleted from this phone too.|ไฟล์ในเครื่องจะถูกลบไปด้วย
file_gone|The file is no longer on this phone|ไม่มีไฟล์นี้ในเครื่องแล้ว
no_app|No app on this phone can open this|ไม่มีแอปในเครื่องที่เปิดสิ่งนี้ได้
no_bookmarks|No bookmarks yet|ยังไม่มีบุ๊กมาร์ก
no_history|No history yet|ยังไม่มีประวัติ
clear_history|Clear history|ล้างประวัติ
clear_history_title|Clear all history?|ล้างประวัติทั้งหมดไหม?
leave_title|Open another app?|เปิดแอปอื่นไหม?
leave_body|%s wants to open another app on this phone.|%s ต้องการเปิดแอปอื่นในเครื่อง
install_title|This page wants you to install an app|หน้านี้ชวนให้ติดตั้งแอป
install_body|%s is sending you to an app store. If you weren\\'t looking for an app, stay here.|%s กำลังพาไปร้านค้าแอป ถ้าคุณไม่ได้ตั้งใจหาแอป แนะนำให้อยู่หน้านี้ต่อ
stay|Stay here|อยู่หน้านี้
go_store|Go to the store|ไปที่ร้านค้า
apk_title|App file blocked|บล็อกไฟล์ติดตั้งแอป
apk_body|%1$s tried to send %2$s, which installs an app. Ads often do this. Nira never installs other apps; you can only keep the file.|%1$s พยายามส่ง %2$s ซึ่งเป็นไฟล์ติดตั้งแอป โฆษณามักทำแบบนี้ Nira ไม่ติดตั้งแอปอื่นให้ ทำได้แค่เก็บไฟล์ไว้
apk_keep|Keep the file only|เก็บไฟล์ไว้เท่านั้น
apk_drop|Don\\'t save|ไม่บันทึก
file_title|Save this file?|บันทึกไฟล์นี้ไหม?
blob_file|This page builds the file itself, so it can\\'t be saved here.|หน้านี้สร้างไฟล์ขึ้นเอง จึงบันทึกจากที่นี่ไม่ได้
popup_blocked|Pop-up blocked|บล็อกหน้าต่างเด้งแล้ว
redirect_blocked|Stopped this page from opening another app|หยุดไม่ให้หน้านี้เปิดแอปอื่นแล้ว
p_offline|Can\\'t reach this site|เข้าเว็บนี้ไม่ได้
p_offline_b|Check the address and your internet connection.|ตรวจที่อยู่เว็บและอินเทอร์เน็ตของคุณ
p_cert|This connection isn\\'t safe|การเชื่อมต่อนี้ไม่ปลอดภัย
p_cert_b|The site\\'s certificate can\\'t be trusted. Someone on the network may be listening, so the page was not opened.|ใบรับรองของเว็บนี้เชื่อถือไม่ได้ อาจมีคนในเครือข่ายดักข้อมูลอยู่ จึงไม่เปิดหน้านี้
p_http|This site has no secure version|เว็บนี้ไม่มีแบบเข้ารหัส
p_http_b|Without encryption, others on the network can see and change this page.|ถ้าเปิดแบบไม่เข้ารหัส คนในเครือข่ายเดียวกันอาจเห็นหรือแก้หน้านี้ได้
p_http_go|Open without encryption|เปิดแบบไม่เข้ารหัส
p_crash|This page stopped working|หน้านี้หยุดทำงาน
p_crash_b|It may have used too much memory.|อาจใช้หน่วยความจำมากเกินไป
p_other|This page didn\\'t load|โหลดหน้านี้ไม่สำเร็จ
e_offline|Couldn\\'t connect. Check the internet and try again.|เชื่อมต่อไม่ได้ ตรวจอินเทอร์เน็ตแล้วลองใหม่
e_check|The site has paused requests from this internet connection for now. Nothing is wrong with the video. Please try again later.|เว็บพักการขอวิดีโอจากเน็ตนี้ไว้ชั่วคราว วิดีโอไม่ได้เสีย รอสักพักแล้วค่อยลองใหม่
e_login|This video needs a signed-in account. Sign in on the site, then turn on \\"Use site sign-in\\" in Settings.|วิดีโอนี้ต้องล็อกอิน ล็อกอินในเว็บนั้นก่อน แล้วเปิด \\"ใช้การล็อกอินของเว็บ\\" ในตั้งค่า
e_protected|This video is copy-protected and can\\'t be saved.|วิดีโอนี้มีระบบป้องกันการคัดลอก จึงบันทึกไม่ได้
e_unsupported|No video found on this page. Play the video first, then try again.|ไม่พบวิดีโอในหน้านี้ ลองกดเล่นวิดีโอก่อนแล้วลองใหม่
e_gone|This video is no longer available.|วิดีโอนี้ไม่มีแล้ว
e_region|This video isn\\'t available in your country.|วิดีโอนี้ดูไม่ได้ในประเทศของคุณ
e_refused|The site refused. Wait a while, or update the video tool in Settings.|เว็บปฏิเสธคำขอ รอสักพัก หรืออัปเดตเครื่องมือวิดีโอในตั้งค่า
e_app|The link turned out to be an app file, so it wasn\\'t saved.|ลิงก์นี้กลายเป็นไฟล์ติดตั้งแอป จึงไม่บันทึก
e_space|Not enough space on this phone.|พื้นที่ในเครื่องไม่พอ
e_other|Something went wrong. Updating the video tool in Settings often helps.|เกิดข้อผิดพลาด การอัปเดตเครื่องมือวิดีโอในตั้งค่ามักช่วยได้
s_browsing|Browsing|การท่องเว็บ
s_search|Search engine|เครื่องมือค้นหา
s_theme|Theme|ธีม
theme_system|Same as phone|ตามเครื่อง
theme_light|Light|สว่าง
theme_dark|Dark|มืด
s_protection|Protection|การป้องกัน
s_shields|Block ads and trackers|บล็อกโฆษณาและตัวติดตาม
s_shields_b|Uses Brave\\'s ad-block engine|ใช้เอนจินบล็อกโฆษณาของ Brave
s_https|Always try the secure version|ลองแบบเข้ารหัสก่อนเสมอ
s_https_b|Asks before opening a site without encryption|ถามก่อนเปิดเว็บที่ไม่เข้ารหัส
s_lists|Update block lists|อัปเดตรายการบล็อก
s_lists_never|Using the lists that came with the app|ใช้รายการที่มากับแอป
s_lists_at|Last updated %s|อัปเดตล่าสุด %s
s_downloads|Downloads|ดาวน์โหลด
s_wifi|Wi-Fi only|เฉพาะ Wi-Fi
s_wifi_b|Pauses instead of using mobile data|หยุดรอแทนการใช้เน็ตมือถือ
s_login|Use site sign-in|ใช้การล็อกอินของเว็บ
s_login_b|Lets the downloader use the cookies of the site you are saving from. Off is safer.|ให้ตัวดาวน์โหลดใช้คุกกี้ของเว็บที่กำลังบันทึก ปิดไว้ปลอดภัยกว่า
s_tool|Update video tool|อัปเดตเครื่องมือวิดีโอ
s_tool_b|yt-dlp %s, from its official GitHub page. Also updates itself when a site turns it away.|yt-dlp %s จาก GitHub ทางการ และอัปเดตเองเมื่อเว็บปฏิเสธ
s_privacy|Privacy|ความเป็นส่วนตัว
s_clear|Clear browsing data|ล้างข้อมูลการท่องเว็บ
s_clear_b|History, cookies and site data. Bookmarks and downloads stay.|ประวัติ คุกกี้ และข้อมูลเว็บ บุ๊กมาร์กและไฟล์ที่บันทึกยังอยู่
s_clear_title|Clear browsing data?|ล้างข้อมูลการท่องเว็บไหม?
s_clear_body|You will be signed out of websites and your tabs will close.|คุณจะออกจากระบบในเว็บต่าง ๆ และแท็บจะปิด
s_exit|Clear when the app closes|ล้างเมื่อปิดแอป
s_exit_b|When you swipe the app away|เมื่อปัดแอปทิ้ง
s_about|About|เกี่ยวกับ
s_default|Make Nira the default browser|ตั้ง Nira เป็นเบราว์เซอร์หลัก
working|Working…|กำลังทำงาน…
up_to_date|Already up to date|เป็นรุ่นล่าสุดแล้ว
updated|Updated|อัปเดตแล้ว
update_failed|Update failed. Check the internet and try again.|อัปเดตไม่สำเร็จ ตรวจอินเทอร์เน็ตแล้วลองใหม่
cleared|Cleared|ล้างแล้ว
note_active|Downloads in progress|กำลังดาวน์โหลด
s_updates|Updates|อัปเดต
s_auto|Update automatically|อัปเดตอัตโนมัติ
s_auto_b|Block lists, the video tool and new versions, once a day; less often on mobile data|รายการบล็อก เครื่องมือวิดีโอ และรุ่นใหม่ของแอป วันละครั้ง ถ้าใช้เน็ตมือถือจะห่างขึ้น
update_ready|Version %s is ready|รุ่น %s พร้อมติดตั้ง
a_version|Version %s|รุ่น %s
a_newest|Version %s, the newest|รุ่น %s ล่าสุดแล้ว
a_never|Not checked for a new version yet|ยังไม่เคยเช็กรุ่นใหม่
a_checking|Checking…|กำลังเช็ก…
a_check|Check for a new version|เช็กรุ่นใหม่
a_install|Update now|อัปเดตเลย
a_app|New versions of Nira|รุ่นใหม่ของ Nira
a_checked|Last checked %s|เช็กล่าสุด %s
a_auto_on|On. New versions install by themselves while you are not using Nira.|เปิดอยู่ รุ่นใหม่จะติดตั้งเองตอนไม่ได้ใช้ Nira
a_auto_ask|Tap here, then turn on the switch, so that new versions install by themselves|แตะตรงนี้แล้วเปิดสวิตช์ เพื่อให้รุ่นใหม่ติดตั้งเอง
a_auto_off|Off. Tap to turn on.|ปิดอยู่ แตะเพื่อเปิด
a_open|Licences|สัญญาอนุญาต
a_gpl|Nira is free software under GPL-3.0, made with yt-dlp, FFmpeg, Brave adblock-rust, EasyList, uBlock filters and more|Nira เป็นซอฟต์แวร์เสรีตาม GPL-3.0 สร้างจาก yt-dlp, FFmpeg, Brave adblock-rust, EasyList, uBlock filters และอื่นๆ
a_source|Source code of Nira|ซอร์สโค้ดของ Nira
update_tap|Tap to update. Your tabs and downloads stay.|แตะเพื่ออัปเดต แท็บและไฟล์ยังอยู่ครบ
update_now|Updating. Nira closes for a moment; open it again after that.|กำลังอัปเดต Nira จะปิดสักครู่ แล้วเปิดใหม่ได้เลย
note_updates|New versions|รุ่นใหม่ของแอป
note_playing|Playing in the background|กำลังเล่นพื้นหลัง
hide_window|Hide, keep the sound|ซ่อนหน้าต่าง เสียงเล่นต่อ
listen_only|Sound only, in the background|ฟังแค่เสียงในพื้นหลัง
subs|Subtitles|ซับไตเติล
subs_in|%s subtitles|ซับ%s
subs_or|%1$s or %2$s subtitles|ซับ%1$sหรือ%2$s
playlists|Playlists|เพลย์ลิสต์
all_songs|All songs|เพลงทั้งหมด
n_songs|Items: %s|%s รายการ
new_playlist|New playlist|สร้างเพลย์ลิสต์ใหม่
playlist_name|Name|ชื่อเพลย์ลิสต์
create|Create|สร้าง
add_playlist|Add to playlist|เพิ่มในเพลย์ลิสต์
added_playlist|Added to the playlist|เพิ่มในเพลย์ลิสต์แล้ว
leave_playlist|Take out of this playlist|เอาออกจากเพลย์ลิสต์นี้
delete_playlist|Delete playlist|ลบเพลย์ลิสต์
delete_playlist_body|The songs and videos themselves stay.|ตัวเพลงและวิดีโอยังอยู่ครบ
empty_playlist|Nothing here yet|ยังไม่มีเพลงในนี้
empty_playlist_hint|In Downloads, tap ⋮ next to a song and choose Add to playlist|ในหน้าดาวน์โหลด แตะ ⋮ ข้างเพลง แล้วเลือก เพิ่มในเพลย์ลิสต์
play_all|Play all|เล่นทั้งหมด
shuffle|Shuffle|สลับเพลง
repeat|Repeat|เล่นวน
repeat_all|The whole list|วนทั้งรายการ
repeat_one|One song|วนเพลงเดียว
repeat_off|Off|ไม่วน
move_up|Move up|เลื่อนขึ้น
move_down|Move down|เลื่อนลง
subs_other|Choose the subtitle language|เลือกภาษาซับ
s_sub|Subtitle language|ภาษาซับไตเติล
subs_auto|automatic|อัตโนมัติ
s_play|Keep playing in the background|เล่นต่อในพื้นหลัง
s_play_b|Sound goes on when you leave the app or lock the screen|เสียงเล่นต่อเมื่อออกจากแอปหรือปิดหน้าจอ
note_finished|Finished downloads|ดาวน์โหลดเสร็จ
'''.strip().split('\n')
P='H:/NiraBrowser/app/src/main/res/'
for i,d in ((1,'values'),(2,'values-th')):
    o=['<?xml version="1.0" encoding="utf-8"?>','<resources>']
    for l in T:
        k=l.split('|'); assert len(k)==3,l
        v=k[i].replace('&','&amp;').replace('<','&lt;')
        o.append(f'    <string name="{k[0]}">{v}</string>')
    q={1:'<item quantity="one">Downloading %d item</item><item quantity="other">Downloading %d items</item>',2:'<item quantity="other">กำลังดาวน์โหลด %d รายการ</item>'}[i]
    o+=[f'    <plurals name="downloading_n">{q}</plurals>','</resources>','']
    open(P+d+'/strings.xml','w',encoding='utf8',newline='\n').write('\n'.join(o))
print(len(T))
