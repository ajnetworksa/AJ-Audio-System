package com.ajnetwork.ajpanel;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Panel text in English and Arabic (full right-to-left UI when Arabic is on). Setting "lang" = en | ar per panel.
 * Times and numbers keep Latin digits in both languages (easier to read across the room).
 */
public final class Lang {
    private Lang() { }
    public static volatile boolean ar;
    private static final Map<String, String[]> T = new HashMap<>();
    private static void t(String k, String en, String arText) { T.put(k, new String[]{en, arText}); }

    static {
        // navigation
        t("home", "Home", "الرئيسية");
        t("rooms", "Rooms", "الغرف");
        t("scenes", "Scenes", "المشاهد");
        t("climate", "Climate", "التكييف");
        t("music", "Music", "الموسيقى");
        t("security", "Security", "الأمان");
        t("apps", "Apps", "التطبيقات");
        t("settings", "Settings", "الإعدادات");
        t("back", "Back", "رجوع");
        // states
        t("on", "On", "تشغيل");
        t("off", "Off", "إيقاف");
        t("open", "Open", "مفتوح");
        t("closed", "Closed", "مغلق");
        t("opening", "Opening", "يفتح");
        t("closing", "Closing", "يغلق");
        t("stop", "Stop", "إيقاف");
        t("open_cmd", "Open", "فتح");
        t("close_cmd", "Close", "إغلاق");
        t("locked", "Locked", "مقفل");
        t("unlocked", "Unlocked", "غير مقفل");
        t("jammed", "Jammed", "عالق");
        t("lock_cmd", "Lock", "قفل");
        t("unlock_cmd", "Unlock", "فتح القفل");
        t("unavailable", "Offline", "غير متصل");
        t("run", "RUN", "تشغيل");
        t("done", "Done", "تم");
        t("cooling", "Cooling", "تبريد");
        t("heating", "Heating", "تدفئة");
        t("drying", "Drying", "تجفيف");
        t("fan_only", "Fan", "مروحة");
        t("idle", "Idle", "في وضع الانتظار");
        t("auto", "Auto", "تلقائي");
        t("cool", "Cool", "تبريد");
        t("heat", "Heat", "تدفئة");
        t("dry", "Dry", "تجفيف");
        t("fan", "Fan", "مروحة");
        t("now", "now", "الآن");
        t("armed_away", "Armed away", "مفعّل (خارج المنزل)");
        t("armed_home", "Armed home", "مفعّل (في المنزل)");
        t("armed_night", "Armed night", "مفعّل (ليلي)");
        t("disarmed", "Disarmed", "غير مفعّل");
        t("triggered", "ALARM", "إنذار");
        t("cleaning", "Cleaning", "ينظف");
        t("docked", "Docked", "في القاعدة");
        // kinds (tile sub line)
        t("k_dimmer", "Dimmer", "إضاءة متدرجة");
        t("k_light", "Light", "إضاءة");
        t("k_switch", "Switch", "مفتاح");
        t("k_fan", "Fan", "مروحة");
        t("k_cover", "Curtain", "ستارة");
        t("k_climate", "AC", "مكيف");
        t("k_heater", "Water heater", "سخان");
        t("k_lock", "Smart lock", "قفل ذكي");
        t("k_scene", "Scene", "مشهد");
        t("k_script", "Routine", "روتين");
        t("k_alarm", "Alarm", "الإنذار");
        t("k_vacuum", "Vacuum", "مكنسة");
        t("k_valve", "Valve", "صمام");
        t("k_button", "Button", "زر");
        t("k_gate", "Gate", "بوابة");
        t("open_gate", "OPEN", "فتح");
        // home
        t("now_playing", "NOW PLAYING", "يعمل الآن");
        t("nothing_playing", "Nothing playing", "لا يوجد تشغيل");
        t("tap_music", "Tap to choose music", "اضغط لاختيار الموسيقى");
        t("energy_today", "ENERGY TODAY", "استهلاك اليوم");
        t("vs_yesterday", "vs yesterday", "مقارنة بالأمس");
        t("lights_on", "%d lights on", "%d أضواء مضاءة");
        t("light_on", "1 light on", "ضوء واحد مضاء");
        t("all_off", "All lights off", "كل الأضواء مطفأة");
        t("k_color_light", "Colour light", "إضاءة ملونة");
        t("colour", "COLOUR", "اللون");
        t("white", "WHITE  ·  warm ↔ cool", "أبيض · دافئ ↔ بارد");
        t("edit", "Edit", "تعديل");
        t("panel_menu", "This panel", "هذه اللوحة");
        t("edit_home", "Edit Home", "تعديل الرئيسية");
        t("hidden_items", "Hidden on this panel", "مخفي على هذه اللوحة");
        t("edit_tip", "Tip: long-press a tile or a room card to edit it (Home, order, hide).", "تلميح: اضغط مطولاً على أي بطاقة أو غرفة لتعديلها (الرئيسية، الترتيب، الإخفاء).");
        t("energy_card", "Energy card", "بطاقة الطاقة");
        t("home_tiles", "HOME TILES", "بطاقات الرئيسية");
        t("add_tile", "Add a tile", "إضافة بطاقة");
        t("automatic", "Automatic", "تلقائي");
        t("remove_home", "On Home", "على الرئيسية");
        t("add_home", "Add to Home", "إضافة للرئيسية");
        t("hide_here", "Hide on this panel", "إخفاء على هذه اللوحة");
        t("earlier", "◀ Earlier", "◀ قبل");
        t("later", "Later ▶", "بعد ▶");
        t("nothing_hidden", "Nothing is hidden.", "لا يوجد شيء مخفي.");
        t("night_guard", "Night security view: red glow on the dimmed screen when a door is open or an alarm goes off", "عرض الأمان الليلي: توهج أحمر على الشاشة المعتمة عند فتح باب أو انطلاق إنذار");
        t("ac_on", "AC on", "التكييف يعمل");
        t("n_open", "%d open", "%d مفتوح");
        t("n_closed", "%d closed", "%d مغلق");
        t("alerts", "ALERTS", "تنبيهات");
        t("all_quiet", "All quiet", "كل شيء آمن");
        t("locks", "LOCKS", "الأقفال");
        t("areas", "AREAS", "المناطق");
        t("smoke_ok", "smoke OK", "الدخان سليم");
        t("no_alarm", "No alarm system in Home Assistant – sensors only", "لا يوجد نظام إنذار في Home Assistant – حساسات فقط");
        t("arm_away", "Away", "خارج المنزل");
        t("arm_home", "Home", "في المنزل");
        t("arm_night", "Night", "ليلي");
        t("disarm", "Disarm", "إلغاء التفعيل");
        t("alarm_code", "Alarm code", "رمز الإنذار");
        t("armed_vacation", "Armed vacation", "مفعل – إجازة");
        t("arming", "Arming…", "جارٍ التفعيل…");
        t("pending", "Pending…", "قيد الانتظار…");
        t("gates", "GATES", "البوابات");
        t("view_talk", "View & talk", "عرض وتحدث");
        t("talk", "Talk", "تحدث");
        t("show_hidden", "Show hidden apps (%d)", "إظهار التطبيقات المخفية (%d)");
        t("hide_hidden", "Hide hidden apps", "إخفاء التطبيقات المخفية");
        t("open_app", "Open", "فتح");
        t("hide_app", "Hide", "إخفاء");
        t("show_app", "Show", "إظهار");
        t("app_info", "App info", "معلومات التطبيق");
        t("uninstall", "Uninstall", "إلغاء التثبيت");
        t("system_app", "System app – it can be hidden, not uninstalled.", "تطبيق نظام – يمكن إخفاؤه ولا يمكن إلغاء تثبيته.");
        t("music_playing", "music playing", "الموسيقى تعمل");
        t("open_n", "%d open", "%d مفتوح");
        t("alarm_chip", "Alarm", "إنذار");
        t("whole_home", "Whole home", "كل المنزل");
        t("this_room", "This room", "هذه الغرفة");
        t("other", "General", "عام");
        t("no_devices", "No devices in this room yet", "لا توجد أجهزة في هذه الغرفة");
        t("no_scenes", "No scenes yet – create them in Home Assistant", "لا توجد مشاهد بعد – أنشئها في Home Assistant");
        t("connect_ha", "Connect Home Assistant", "اربط Home Assistant");
        t("connect_ha_sub", "Tap here and sign in with this panel's Home Assistant username and password.", "اضغط هنا وسجّل الدخول باسم المستخدم وكلمة المرور الخاصة بهذه الشاشة في Home Assistant.");
        t("sign_in", "Sign in", "تسجيل الدخول");
        t("sign_in_title", "Sign in to Home Assistant", "تسجيل الدخول إلى Home Assistant");
        t("sign_in_hint", "Use this panel's own Home Assistant user (e.g. panel-majlis, not an admin). The password is not stored – the panel keeps only a token.", "استخدم مستخدم Home Assistant الخاص بهذه الشاشة (مثل panel-majlis وليس مديراً). لا تُحفظ كلمة المرور – تحتفظ الشاشة برمز فقط.");
        t("ha_address", "Home Assistant address", "عنوان Home Assistant");
        t("username", "Username", "اسم المستخدم");
        t("password", "Password", "كلمة المرور");
        t("also_music", "Also sign in to Music Assistant with the same user", "تسجيل الدخول أيضاً إلى Music Assistant بنفس المستخدم");
        t("signing_in", "Signing in…", "جارٍ تسجيل الدخول…");
        t("ha_offline", "Home Assistant not reachable", "تعذر الوصول إلى Home Assistant");
        t("ha_token_bad", "Home Assistant token rejected", "رمز Home Assistant مرفوض");
        t("connecting", "Connecting…", "جارٍ الاتصال…");
        t("devices_n", "%d devices", "%d أجهزة");
        t("brightness", "Brightness", "السطوع");
        t("position", "Position", "الموضع");
        t("target", "Target", "الهدف");
        t("mode", "Mode", "الوضع");
        t("all_rooms", "ALL ROOMS", "كل الغرف");
        t("vol", "Vol", "الصوت");
        t("enter_pin", "Enter PIN", "أدخل الرمز");
        t("wrong_pin", "Wrong PIN", "رمز خاطئ");
        t("cancel", "Cancel", "إلغاء");
        // cameras, door station, intercom, notifications (0.10 / 0.11)
        t("cameras", "Cameras", "الكاميرات");
        t("door", "Door", "الباب");
        t("door_station", "Door station", "محطة الباب");
        t("intercom", "Intercom", "الاتصال الداخلي");
        t("no_cameras", "No cameras for this panel", "لا توجد كاميرات لهذه الشاشة");
        t("camera_offline", "Camera not available", "الكاميرا غير متاحة");
        t("live", "LIVE", "مباشر");
        t("ringing", "is at the door", "عند الباب");
        t("doorbell", "Doorbell", "جرس الباب");
        t("answer", "Answer", "رد");
        t("reject", "Reject", "رفض");
        t("hang_up", "Hang up", "إنهاء");
        t("open_door", "Open %s", "فتح %s");
        t("door_opened", "%s opened", "تم فتح %s");
        t("door_failed", "Could not open – try again", "تعذر الفتح – حاول مرة أخرى");
        t("answered_by", "Answered by %s", "رد عليه %s");
        t("talking", "Talking…", "جارٍ التحدث…");
        t("connecting_call", "Connecting…", "جارٍ الاتصال…");
        t("call_failed", "Call could not start", "تعذر بدء المكالمة");
        t("no_talk", "Talking is not available – the door station needs Intercom 1.10+", "التحدث غير متاح – تحتاج محطة الباب إلى الإصدار 1.10 أو أحدث");
        t("mic_off", "Mic off", "الميكروفون مغلق");
        t("mute", "Mute", "كتم");
        t("calling", "Calling…", "جارٍ الاتصال…");
        t("incoming_call", "is calling", "يتصل بك");
        t("call", "Call", "اتصال");
        t("no_displays", "No other panels online", "لا توجد شاشات أخرى متصلة");
        t("busy", "Busy", "مشغول");
        t("dnd", "Do not disturb", "عدم الإزعاج");
        t("available", "Available", "متاح");
        t("last_visitors", "LAST VISITORS", "آخر الزوار");
        t("no_visitors", "No visitors yet", "لا يوجد زوار بعد");
        t("doors", "DOORS", "الأبواب");
        t("panels", "PANELS", "الشاشات");
        t("notifications", "Notifications", "الإشعارات");
        t("no_notifications", "No notifications", "لا توجد إشعارات");
        t("mark_read", "Mark all read", "تحديد الكل كمقروء");
        t("just_now", "just now", "الآن");
        t("min_ago", "%d min ago", "منذ %d دقيقة");
        t("h_ago", "%d h ago", "منذ %d ساعة");
        t("no_apps", "No apps", "لا توجد تطبيقات");
        t("welcome", "Welcome", "أهلاً وسهلاً");
        t("humidity", "Humidity", "الرطوبة");
        // weather sheet
        t("weather", "Weather", "الطقس");
        t("feels_like", "Feels like", "الحرارة المحسوسة");
        t("wind", "Wind", "الرياح");
        t("pressure", "Pressure", "الضغط");
        t("uv_index", "UV index", "الأشعة فوق البنفسجية");
        t("visibility", "Visibility", "الرؤية");
        t("clouds", "Clouds", "الغيوم");
        t("dew_point", "Dew point", "نقطة الندى");
        t("next_hours", "Next hours", "الساعات القادمة");
        t("next_days", "Next days", "الأيام القادمة");
        t("today", "Today", "اليوم");
        t("hour_now", "Now", "الآن");
        t("temperature", "Temperature", "الحرارة");
        t("openings", "Doors & windows", "الأبواب والنوافذ");
        t("motion", "Motion", "الحركة");
        t("detected", "Detected", "تم الرصد");
        t("clear", "Clear", "لا يوجد");
        t("smoke", "Smoke / leak", "دخان / تسرب");
        t("ok", "OK", "سليم");
        t("all_closed", "All closed", "الكل مغلق");
    }

    // ------------------------------------------------------------------ music screen (keyed by its English text)
    private static final Map<String, String> TR = new HashMap<>();
    private static void r(String en, String arText) { TR.put(en, arText); }
    static {
        r("Add", "إضافة");
        r("Albums", "الألبومات");
        r("All ", "الكل ");
        r("All rooms", "كل الغرف");
        r("Anything you play here is heard there too", "كل ما تشغله هنا يُسمع هناك أيضاً");
        r("App update", "تحديث التطبيق");
        r("Artists", "الفنانون");
        r("Break", "استراحة");
        r("Browse", "تصفح");
        r("Cancel", "إلغاء");
        r("Change", "تغيير");
        r("Close", "إغلاق");
        r("Couldn't load the library (", "تعذر تحميل المكتبة (");
        r("Done", "تم");
        r("Downloading…", "جارٍ التنزيل…");
        r("Everywhere", "في كل مكان");
        r("Group rooms", "تجميع الغرف");
        r("Group rooms…", "تجميع الغرف…");
        r("Group this room", "ضم هذه الغرفة");
        r("Group", "تجميع");
        r("Groups", "المجموعات");
        r("Install?", "تثبيت؟");
        r("Join", "انضمام");
        r("Library", "المكتبة");
        r("Live", "مباشر");
        r("Loading rooms…", "جارٍ تحميل الغرف…");
        r("Loading…", "جارٍ التحميل…");
        r("Music", "الموسيقى");
        r("Mute this room", "كتم هذه الغرفة");
        r("Next", "التالي");
        r("Nothing found for “", "لا توجد نتائج لـ “");
        r("Nothing here yet – add music in Music Assistant", "لا يوجد شيء بعد – أضف الموسيقى في Music Assistant");
        r("Nothing played yet", "لم يتم تشغيل شيء بعد");
        r("Nothing playing", "لا يوجد تشغيل");
        r("Offline", "غير متصل");
        r("On a break from ", "في استراحة من ");
        r("Only ", "فقط ");
        r("Only this room", "هذه الغرفة فقط");
        r("Open Music", "فتح الموسيقى");
        r("Or rooms (", "أو الغرف (");
        r("Paused", "متوقف مؤقتاً");
        r("Pick a group to play in all its rooms. To make a new group, use Group rooms.", "اختر مجموعة للتشغيل في كل غرفها. لإنشاء مجموعة جديدة استخدم تجميع الغرف.");
        r("Pick rooms", "اختيار الغرف");
        r("Pick something in Music, or play from the AJ Audio app, AirPlay or Bluetooth.", "اختر شيئاً من المكتبة، أو شغّل من تطبيق AJ Audio أو AirPlay أو البلوتوث.");
        r("Play in ", "تشغيل في ");
        r("Play music in other rooms", "تشغيل الموسيقى في غرف أخرى");
        r("Play on ", "تشغيل على ");
        r("Play on", "تشغيل على");
        r("Play or pause", "تشغيل أو إيقاف مؤقت");
        r("Play this panel in…", "تشغيل صوت هذه الشاشة في…");
        r("Play", "تشغيل");
        r("Played by ", "شغّلها ");
        r("Playing ", "يعمل ");
        r("Playing in other rooms", "يعمل في غرف أخرى");
        r("Playing in: ", "يعمل في: ");
        r("Playing with this room", "يعمل مع هذه الغرفة");
        r("Playing “", "يتم تشغيل “");
        r("Playing", "يعمل الآن");
        r("Playlists", "قوائم التشغيل");
        r("Previous", "السابق");
        r("Radio", "الراديو");
        r("Recent", "الأخيرة");
        r("Rejoin", "العودة");
        r("Results for “", "نتائج “");
        r("Rooms", "الغرف");
        r("Scenes", "المشاهد");
        r("Search songs, artists, radio", "ابحث عن أغانٍ أو فنانين أو راديو");
        r("Searching for “", "جارٍ البحث عن “");
        r("Share", "مشاركة");
        r("Sharing stopped", "توقفت المشاركة");
        r("Songs", "الأغاني");
        r("Speakers", "السماعات");
        r("Starting: ", "جارٍ البدء: ");
        r("Starting…", "جارٍ البدء…");
        r("Stop sharing", "إيقاف المشاركة");
        r("Stop", "إيقاف");
        r("Take a break from ", "استراحة من ");
        r("Take a break", "خذ استراحة");
        r("Tap Install in the Android window", "اضغط تثبيت في نافذة أندرويد");
        r("Tap to play on ", "اضغط للتشغيل على ");
        r("Tap to play", "اضغط للتشغيل");
        r("This room is in it", "هذه الغرفة ضمنها");
        r("This room", "هذه الغرفة");
        r("Tick the rooms that should play together with ", "حدد الغرف التي تعمل مع ");
        r("Try again", "حاول مجدداً");
        r("Unmute this room", "إلغاء كتم هذه الغرفة");
        r("Until 07:00", "حتى 07:00");
        r("Until I stop my own music", "حتى أوقف موسيقاي");
        r("Until the group's music ends", "حتى تنتهي موسيقى المجموعة");
        r("Update", "تحديث");
        r("Volume · ", "الصوت · ");
        r("Whatever plays on ", "كل ما يعمل على ");
        r("Where this room plays now", "أين تعمل هذه الغرفة الآن");
        r("Where to play", "مكان التشغيل");
        r("You have ", "لديك ");
        r("AJ Panel vX is available", "يتوفر AJ Panel vX");
        r("This panel runs Android ", "هذه الشاشة تعمل بنظام أندرويد ");
        r("What works on this panel, in sync in every room:\n", "ما يعمل على هذه الشاشة بتزامن في كل غرفة:\n");
        r("My playlists", "قوائمي");
        r("Status", "الحالة");
        r("Sign in", "تسجيل الدخول");
        r("Look & screen", "المظهر والشاشة");
        r("PINs", "الرموز السرية");
        r("Updates", "التحديثات");
        r("Diagnostics", "التشخيص");
        r("Sync player", "مشغل المزامنة");
        r("Signed in as", "مسجل باسم");
        r("Music server", "خادم الموسيقى");
        r("Player id", "معرف المشغل");
        r("Only YouTube links can be played in the rooms", "يمكن تشغيل روابط يوتيوب فقط في الغرف");
        r("In YouTube: Share → Play in my rooms", "في يوتيوب: مشاركة ← تشغيل في غرفي");
        r("Add to playlist", "إضافة إلى قائمة");
        r("New playlist", "قائمة جديدة");
        r("Playlist name", "اسم القائمة");
        r("Shared with everyone", "مشتركة مع الجميع");
        r("Create", "إنشاء");
        r("Playlist created", "تم إنشاء القائمة");
        r("Added to ", "أضيفت إلى ");
        r("Couldn't add: ", "تعذرت الإضافة: ");
        r("Couldn't create: ", "تعذر الإنشاء: ");
        r("No playlists yet – make one, then add songs with +", "لا توجد قوائم بعد – أنشئ قائمة ثم أضف الأغاني بزر +");
        r("Your playlists", "قوائمك");
        r("Shared", "مشتركة");
        r("Mine", "خاصة بي");
        r("songs", "أغنية");
        r("Back", "رجوع");
        r("Play all", "تشغيل الكل");
        r("Empty – add songs with + in Songs or search", "فارغة – أضف الأغاني بزر + من الأغاني أو البحث");
    }
    /** English text of the music screen → Arabic when Arabic is on (unknown text stays English) */
    public static String tr(String en) { if (!ar) return en; String a = TR.get(en); return a == null ? en : a; }

    public static String s(String key) {
        String[] v = T.get(key);
        if (v == null) return key;
        return ar ? v[1] : v[0];
    }
    public static String f(String key, int n) { return String.format(Locale.US, s(key), n); }
    public static String fs(String key, String v) { return String.format(Locale.US, s(key), v); }

    /** locale for day and month names; Latin digits */
    public static Locale locale() { return ar ? Locale.forLanguageTag("ar-SA-u-nu-latn") : Locale.UK; }

    /** HA state → short label */
    public static String state(String st) {
        if (st == null) return "";
        String k = st.toLowerCase(Locale.ROOT);
        if (T.containsKey(k)) return s(k);
        if (k.equals("unknown")) return s("unavailable");
        return st;
    }
}
