package com.humming.keyboard

import dev.patrickgold.florisboard.app.Routes
import java.util.Locale

/** Index behind Settings > Search (SettingsIndexTest). */
object SettingsIndex {
    private const val EXPECTED_FIELDS = 4
    enum class Screen(internal val dest: Any) {
        STICKERS(Routes.Settings.Stickers),
        VOICE(Routes.Settings.Voice),
        LANGUAGES(Routes.Settings.Localization),
        THEME(Routes.Settings.Theme),
        KEYBOARD(Routes.Settings.Keyboard),
        FEEDBACK(Routes.Settings.InputFeedback),
        TOOLBAR(Routes.Settings.Smartbar),
        TYPING(Routes.Settings.Typing),
        SHORTCUTS(Routes.Settings.TextShortcuts),
        DICTIONARY(Routes.Settings.Dictionary),
        GESTURES(Routes.Settings.Gestures),
        CLIPBOARD(Routes.Settings.Clipboard),
        EMOJI(Routes.Settings.Media),
        PRIVACY(Routes.Settings.Privacy),
        UPDATES(Routes.Settings.Updates),
        BACKUP(Routes.Settings.Backup),
        RESTORE(Routes.Settings.Restore),
        OTHER(Routes.Settings.Other),
        ABOUT(Routes.Settings.About),
    }
    data class Entry(val title: String, val path: String, val screen: Screen, val keywords: String = "")
    private data class IndexedEntry(val entry: Entry, val titleLower: String, val hayLower: String)
    private val RAW_ENTRIES = """
        Voice model (Fast / Best / Multilingual)|Voice|VOICE|dictation parakeet ultra engine model download offline speech;\
        Speech engine (Offline / Online Connected)|Voice|VOICE|speech engine offline online connected;\
        Preview while speaking|Voice|VOICE|live preview transcript reduced motion;\
        Edit by voice|Voice|VOICE|voice edit command change delete capitalize undo;\
        Pause media while dictating|Voice|VOICE|pause video audio music youtube focus;\
        Sound cues|Voice|VOICE|sound chime beep cue audio;\
        Quick Settings tile|Voice|VOICE|quick settings tile offline sheet;\
        AI clean-up|Voice|VOICE|ai llm polish openai anthropic gemini ollama;\
        Download on \
        Wi-Fi only|Voice|VOICE|data mobile network model;Clean mode (remove um, uh)|Voice|VOICE|filler punctuation \
        dictation;Remove filler words|Voice|VOICE|filler um uh er hmm you know dictation;Accuracy mode (strict \
        clean-up)|Voice|VOICE|accuracy filler like basically you know period strict;Bluetooth headset \
        microphone|Voice|VOICE|bt mic headset;Voice incognito|Voice|VOICE|privacy history dictation;Dictation \
        history retention|Voice|VOICE|history keep delete;Personal dictionary for dictation|Voice|VOICE|names words \
        spelling replace replacement snippet;Languages and layouts|Languages & layouts|LANGUAGES|language \
        multilingual layout qwerty azerty qwertz subtype spanish german french add;Theme (light, dark, \
        AMOLED)|Theme|THEME|dark light black amoled night day colour color;Accent colour|Theme|THEME|color colour \
        custom accent;Background image|Theme|THEME|photo picture wallpaper background image;Theme editor (colours, \
        fonts, key shapes)|Theme|THEME|font family color colour custom corner shape editor;Keyboard \
        height|Keyboard|KEYBOARD|size tall height bigger smaller;Key spacing|Keyboard|KEYBOARD|gap spacing key size;\
        Font size|Keyboard|KEYBOARD|font text size label;Number row|Keyboard|KEYBOARD|numbers digits row;Long-press \
        symbols (hints)|Keyboard|KEYBOARD|long press symbols hint popup;Long-press delay|Keyboard|KEYBOARD|long \
        press delay;Key repeat speed|Keyboard|KEYBOARD|repeat delete backspace hold speed fast slow;Double-tap \
        speed|Keyboard|KEYBOARD|double tap space period shift caps lock speed;One-handed mode|Keyboard|KEYBOARD|one \
        hand left right thumb;Split keyboard (landscape, tablets)|Keyboard|KEYBOARD|split tablet landscape;Floating \
        keyboard|Keyboard|KEYBOARD|float floating move drag;Bottom offset|Keyboard|KEYBOARD|offset bottom gesture \
        bar;Key press sound|Keyboard > Input feedback|FEEDBACK|sound audio click volume;Vibration on key \
        press|Keyboard > Input feedback|FEEDBACK|vibration haptic vibrate;Voice button size|Smartbar|TOOLBAR|mic \
        microphone voice button size bigger smaller;Animate the toolbar|Smartbar|TOOLBAR|animation slide smartbar;\
        Toolbar buttons (add, remove, reorder)|Smartbar|TOOLBAR|toolbar smartbar quick actions buttons reorder;\
        Autocorrect strength|Typing > Prediction|TYPING|autocorrect correction strength aggressive mild off;\
        Next-word prediction|Typing > Prediction|TYPING|prediction next word;Learn from my typing|Typing > \
        Prediction|TYPING|learning learn personal words privacy;Clear learned words|Privacy|PRIVACY|forget reset \
        learned delete;Emoji in suggestions|Typing > Prediction|TYPING|emoji suggestion strip;Suggestions \
        on/off|Typing|TYPING|suggestions strip candidates;Auto-capitalisation|Typing|TYPING|capital caps \
        capitalization;Double-space period|Typing|TYPING|period full stop space;Text shortcuts (text \
        expansion)|Typing > Text shortcuts|SHORTCUTS|shortcut expansion snippet phrase macro;Personal \
        dictionary|Typing > Dictionary|DICTIONARY|dictionary words user;Glide typing \
        (swipe)|Gestures|GESTURES|glide swipe gesture typing trail;Swipe gestures|Gestures|GESTURES|swipe up down \
        left right space bar delete cursor trackpad;Clipboard history|Clipboard|CLIPBOARD|clipboard copy paste \
        history;Clipboard retention|Clipboard|CLIPBOARD|clipboard keep delete clean old retention;Emoji skin tone \
        and history|Emoji|EMOJI|emoji skin tone recent history;Sticker panel|Emoji > Stickers & \
        GIFs|STICKERS|sticker stickers panel pack;Add my own stickers|Emoji > Stickers & GIFs|STICKERS|sticker \
        import image photo own custom;Online GIF search|Emoji > Stickers & GIFs|STICKERS|gif gifs animated search \
        online openverse network;Smart prediction strength (neural model)|Typing > Prediction|TYPING|neural smart \
        ai model prediction strength next word;Weight of my own typing|Typing > Prediction|TYPING|personal learning \
        weight history;Suggestions shown in the strip|Typing > Prediction|TYPING|suggestion count number candidates \
        strip slots;Best suggestion in the middle|Typing > Prediction|TYPING|strip order middle left layout \
        suggestion position;Emoji search (type :word)|Emoji|EMOJI|emoji search colon find;Incognito \
        mode|Privacy|PRIVACY|incognito private privacy;Privacy and network|Privacy|PRIVACY|privacy network offline \
        internet data;App updates (check, install automatically)|Updates|UPDATES|update upgrade new version install \
        automatic auto apk;Export settings to a file|Other > Backup|BACKUP|export backup save file settings;Import \
        settings from a file|Other > Restore|RESTORE|import restore load file settings;Settings app \
        theme|Other|OTHER|app theme settings language icon;Licences|About|ABOUT|licence license open source notice \
        parakeet credits;Undo autocorrect on backspace|Typing > Prediction|TYPING|undo cancel revert autocorrect \
        backspace erase delete
    """.trimIndent()
    private val WS_RE = Regex("\\s+")
    private val indexed: List<IndexedEntry> by lazy {
        RAW_ENTRIES.replace("\\\n", "").split(';').mapNotNull { row ->
            val p = row.split('|')
            if (p.size != EXPECTED_FIELDS) return@mapNotNull null
            val e = Entry(p[0], p[1], Screen.valueOf(p[2]), p[3])
            IndexedEntry(e, e.title.lowercase(Locale.ROOT), "${e.title} ${e.path} ${e.keywords}".lowercase(Locale.ROOT))
        }
    }
    val entries: List<Entry> by lazy { indexed.map { it.entry } }
    fun search(query: String): List<Entry> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return entries
        val terms = q.split(WS_RE)
        return indexed.mapNotNull { item ->
            val hits = terms.count { item.hayLower.contains(it) }
            if (hits != terms.size) return@mapNotNull null
            val score = hits * 10 +
                (if (item.titleLower.startsWith(q)) 5 else 0) +
                (if (item.titleLower.contains(q)) 3 else 0)
            item.entry to score
        }.sortedByDescending { it.second }.map { it.first }
    }
    fun route(e: Entry): Any = e.screen.dest
}
