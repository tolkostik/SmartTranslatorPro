#!/usr/bin/env python3
"""Παράγει values/strings.xml (Ελληνικά, προεπιλογή) και values-en/strings.xml από ένα κοινό λεξικό,
ώστε οι δύο γλώσσες να έχουν πάντα τα ίδια κλειδιά. Για νέα γλώσσα: πρόσθεσε στήλη και φάκελο values-xx."""
import os, sys
from xml.sax.saxutils import escape

S = {
 "app_name": ("Smart Translator Pro", "Smart Translator Pro"),
 "tab_translate": ("Μετάφραση", "Translate"),
 "tab_conversation": ("Συνομιλία", "Conversation"),
 "tab_camera": ("Κάμερα", "Camera"),
 "tab_history": ("Ιστορικό", "History"),
 "tab_settings": ("Ρυθμίσεις", "Settings"),
 "lang_auto": ("Αυτόματη αναγνώριση", "Detect language"),
 "search_language": ("Αναζήτηση γλώσσας", "Search language"),
 "offline_available": ("Διαθέσιμη offline", "Available offline"),
 "input_hint": ("Πληκτρολογήστε ή πείτε κάτι…", "Type or say something…"),
 "translate": ("Μετάφραση", "Translate"),
 "translating": ("Μετάφραση…", "Translating…"),
 "swap": ("Αντιστροφή γλωσσών", "Swap languages"),
 "clear": ("Καθαρισμός", "Clear"),
 "paste": ("Επικόλληση", "Paste"),
 "copy": ("Αντιγραφή", "Copy"),
 "copied": ("Αντιγράφηκε", "Copied"),
 "copy_original": ("Αντιγραφή κειμένου", "Copy text"),
 "share": ("Κοινοποίηση", "Share"),
 "speak": ("Εκφώνηση", "Speak"),
 "speak_source": ("Εκφώνηση κειμένου πηγής", "Speak source text"),
 "speak_now": ("Ομιλία στο μικρόφωνο", "Speak into microphone"),
 "stop": ("Διακοπή", "Stop"),
 "favorite": ("Προσθήκη στα αγαπημένα", "Add to favourites"),
 "unfavorite": ("Αφαίρεση από τα αγαπημένα", "Remove from favourites"),
 "delete": ("Διαγραφή", "Delete"),
 "download": ("Λήψη", "Download"),
 "cancel": ("Άκυρο", "Cancel"),
 "retry": ("Δοκιμή ξανά", "Try again"),
 "back": ("Πίσω", "Back"),
 "save": ("Αποθήκευση", "Save"),
 "saved": ("Αποθηκεύτηκε ✓", "Saved ✓"),
 "open_settings": ("Ρυθμίσεις", "Settings"),
 "mode_online_short": ("Online", "Online"),
 "mode_offline_short": ("Offline", "Offline"),
 "detected_language": ("Αναγνωρίστηκε: %1$s", "Detected: %1$s"),
 "via_online": ("Online μετάφραση", "Online translation"),
 "via_offline": ("Offline μετάφραση στη συσκευή", "Offline, on-device translation"),
 "listening_in": ("Ακούω (%1$s)…", "Listening (%1$s)…"),
 "swap_needs_source": ("Επιλέξτε γλώσσα πηγής ή μεταφράστε πρώτα για να αναγνωριστεί.", "Choose a source language, or translate first so it can be detected."),
 "same_language": ("Η γλώσσα πηγής και η γλώσσα στόχος είναι ίδιες.", "Source and target languages are the same."),
 "downloading_packs": ("Λήψη πακέτων γλώσσας… (περίπου 30 MB το καθένα)", "Downloading language packs… (about 30 MB each)"),
 "download_packs": ("Λήψη πακέτων", "Download packs"),
 "manage_packs": ("Πακέτα γλωσσών", "Language packs"),
 "manage_packs_desc": ("Λήψη/διαγραφή πακέτων για offline μετάφραση και OCR", "Download or delete packs for offline translation and OCR"),
 # Σφάλματα
 "err_backend_not_configured": ("Δεν έχει ρυθμιστεί server για online μετάφραση (Ρυθμίσεις → Server μετάφρασης).", "No server is set up for online translation (Settings → Translation server)."),
 "err_no_internet": ("Δεν υπάρχει σύνδεση στο internet.", "No internet connection."),
 "err_timeout": ("Ο server άργησε να απαντήσει. Δοκιμάστε ξανά.", "The server took too long to respond. Please try again."),
 "err_unauthorized": ("Ο server απέρριψε το αίτημα: ελέγξτε το κλειδί εφαρμογής (app token).", "The server rejected the request: check the app token."),
 "err_quota": ("Εξαντλήθηκε το όριο χρήσης της υπηρεσίας μετάφρασης.", "The translation service usage limit has been reached."),
 "err_bad_request": ("Η υπηρεσία δεν δέχτηκε το αίτημα (π.χ. μη υποστηριζόμενη γλώσσα).", "The service rejected the request (e.g. unsupported language)."),
 "err_server": ("Σφάλμα του server μετάφρασης.", "Translation server error."),
 "err_bad_response": ("Μη έγκυρη απάντηση από τον server.", "Invalid response from the server."),
 "err_missing_models": ("Για offline μετάφραση χρειάζονται τα πακέτα: %1$s.", "Offline translation needs these packs: %1$s."),
 "err_detect": ("Δεν αναγνωρίστηκε η γλώσσα. Επιλέξτε τη γλώσσα πηγής.", "Could not detect the language. Please choose the source language."),
 "err_too_long": ("Το κείμενο είναι πολύ μεγάλο (μέγιστο %1$d χαρακτήρες).", "The text is too long (maximum %1$d characters)."),
 "err_ocr_pack": ("Για αναγνώριση κειμένου σε %1$s χρειάζεται το πακέτο OCR.", "Recognising text in %1$s needs its OCR pack."),
 "err_mlkit": ("Σφάλμα ML Kit: %1$s", "ML Kit error: %1$s"),
 "err_generic": ("Κάτι πήγε στραβά: %1$s", "Something went wrong: %1$s"),
 "err_generic_short": ("Κάτι πήγε στραβά.", "Something went wrong."),
 "err_wifi_required": ("Οι λήψεις επιτρέπονται μόνο μέσω Wi-Fi. Συνδεθείτε σε Wi-Fi ή αλλάξτε τη ρύθμιση.", "Downloads are allowed on Wi-Fi only. Connect to Wi-Fi or change the setting."),
 "error_no_app": ("Δεν βρέθηκε εφαρμογή για αυτή την ενέργεια.", "No app found for this action."),
 # Ομιλία
 "perm_mic_denied": ("Χρειάζεται άδεια μικροφώνου για αναγνώριση ομιλίας.", "Microphone permission is needed for speech recognition."),
 "speech_unavailable": ("Η συσκευή δεν διαθέτει υπηρεσία αναγνώρισης ομιλίας (π.χ. εφαρμογή Google).", "This device has no speech recognition service (e.g. the Google app)."),
 "speech_no_match": ("Δεν αναγνωρίστηκε ομιλία. Δοκιμάστε ξανά.", "No speech recognised. Please try again."),
 "speech_network": ("Η αναγνώριση ομιλίας χρειάζεται σύνδεση ή εγκατεστημένη offline γλώσσα ομιλίας.", "Speech recognition needs a connection or an installed offline speech language."),
 "speech_busy": ("Η αναγνώριση ομιλίας είναι απασχολημένη. Δοκιμάστε ξανά.", "Speech recognition is busy. Please try again."),
 "speech_audio": ("Σφάλμα ήχου μικροφώνου.", "Microphone audio error."),
 "speech_lang_unsupported": ("Η γλώσσα αυτή δεν υποστηρίζεται για αναγνώριση ομιλίας στη συσκευή.", "This language is not supported for speech recognition on this device."),
 "speech_generic": ("Σφάλμα αναγνώρισης ομιλίας.", "Speech recognition error."),
 "tts_missing_data": ("Λείπει η φωνή για αυτή τη γλώσσα.", "The voice for this language is missing."),
 "tts_not_supported": ("Η μηχανή φωνής δεν υποστηρίζει αυτή τη γλώσσα.", "The speech engine does not support this language."),
 "tts_not_ready": ("Η μηχανή φωνής δεν είναι διαθέσιμη.", "The speech engine is not available."),
 "tts_error": ("Σφάλμα εκφώνησης.", "Speech output error."),
 "install_voices": ("Εγκατάσταση φωνών", "Install voices"),
 "install_voices_desc": ("Λήψη φωνών κειμένου-σε-ομιλία από τη μηχανή της συσκευής", "Download text-to-speech voices from the device engine"),
 # Συνομιλία
 "face_to_face": ("Πρόσωπο με πρόσωπο", "Face to face"),
 "face_to_face_hint": ("Εδώ εμφανίζεται η μετάφραση για τον συνομιλητή απέναντι.", "The translation for the person opposite appears here."),
 "clear_conversation": ("Καθαρισμός συνομιλίας", "Clear conversation"),
 "conversation_empty": ("Πατήστε το μικρόφωνο της γλώσσας σας και μιλήστε. Η μετάφραση εμφανίζεται και εκφωνείται για τον άλλον.", "Tap the microphone for your language and speak. The translation is shown and spoken for the other person."),
 "type": ("Πληκτρολόγηση", "Type"),
 "type_in": ("Πληκτρολόγηση (%1$s)", "Type (%1$s)"),
 # Κάμερα
 "capture": ("Λήψη φωτογραφίας", "Take photo"),
 "captured_image": ("Φωτογραφία", "Photo"),
 "gallery": ("Συλλογή", "Gallery"),
 "flash": ("Φακός", "Flashlight"),
 "new_photo": ("Νέα φωτογραφία", "New photo"),
 "camera_error": ("Η κάμερα δεν ξεκίνησε: %1$s", "The camera could not start: %1$s"),
 "perm_camera_rationale": ("Για μετάφραση με την κάμερα χρειάζεται άδεια κάμερας. Μπορείτε επίσης να επιλέξετε εικόνα από τη συλλογή.", "Camera translation needs camera permission. You can also pick an image from the gallery."),
 "allow_camera": ("Άδεια κάμερας", "Allow camera"),
 "recognizing_text": ("Αναγνώριση κειμένου…", "Recognising text…"),
 "recognized_text": ("Κείμενο που αναγνωρίστηκε (μπορείτε να το διορθώσετε)", "Recognised text (you can edit it)"),
 "ocr_no_text": ("Δεν βρέθηκε κείμενο στην εικόνα. Δοκιμάστε πιο κοντά, με καλό φωτισμό, ή ελέγξτε τη γλώσσα κειμένου.", "No text found in the image. Try closer, with good lighting, or check the text language."),
 "ocr_pack_needed": ("Για ανάγνωση κειμένου σε %1$s χρειάζεται πακέτο OCR (1–5 MB).", "Reading text in %1$s needs an OCR pack (1–5 MB)."),
 # Ιστορικό
 "history_all": ("Όλα", "All"),
 "history_favorites": ("Αγαπημένα", "Favourites"),
 "search_history": ("Αναζήτηση στο ιστορικό", "Search history"),
 "history_empty": ("Δεν υπάρχουν μεταφράσεις ακόμα.", "No translations yet."),
 "favorites_empty": ("Πατήστε το αστέρι σε μια μετάφραση για να την κρατήσετε εδώ.", "Tap the star on a translation to keep it here."),
 "clear_history": ("Διαγραφή ιστορικού", "Clear history"),
 "clear_history_text": ("Διαγράφονται οι μεταφράσεις που είναι αποθηκευμένες στη συσκευή.", "Translations stored on this device will be deleted."),
 "clear_keep_favorites": ("Κράτα τα αγαπημένα", "Keep favourites"),
 "clear_all": ("Όλα", "Everything"),
 # Ρυθμίσεις
 "set_appearance": ("Εμφάνιση", "Appearance"),
 "set_theme": ("Θέμα", "Theme"),
 "theme_system": ("Συστήματος", "System"),
 "theme_light": ("Φωτεινό", "Light"),
 "theme_dark": ("Σκούρο", "Dark"),
 "set_app_language": ("Γλώσσα εφαρμογής", "App language"),
 "set_translation": ("Μετάφραση", "Translation"),
 "set_mode": ("Τρόπος μετάφρασης", "Translation mode"),
 "mode_auto": ("Αυτόματα", "Automatic"),
 "mode_online": ("Online", "Online"),
 "mode_offline": ("Offline", "Offline"),
 "mode_auto_desc": ("Online όταν υπάρχει σύνδεση και server· αλλιώς offline με τα κατεβασμένα πακέτα.", "Online when connected and a server is set; otherwise offline using downloaded packs."),
 "mode_online_desc": ("Πάντα μέσω του server μετάφρασης (καλύτερη ποιότητα, χρειάζεται internet).", "Always through the translation server (best quality, needs internet)."),
 "mode_offline_desc": ("Πάντα στη συσκευή με ML Kit. Δεν στέλνεται κείμενο στο internet.", "Always on-device with ML Kit. No text is sent over the internet."),
 "set_backend": ("Server μετάφρασης", "Translation server"),
 "set_backend_desc": ("Η διεύθυνση του δικού σας backend (π.χ. Cloudflare Worker). Το κλειδί DeepL/Google φυλάσσεται μόνο στον server, ποτέ στην εφαρμογή.", "The address of your own backend (e.g. a Cloudflare Worker). The DeepL/Google key is kept only on the server, never in the app."),
 "backend_url": ("Διεύθυνση server (https)", "Server URL (https)"),
 "https_required": ("Απαιτείται https://", "https:// is required"),
 "app_token": ("Κλειδί εφαρμογής (APP_TOKEN, προαιρετικό)", "App token (APP_TOKEN, optional)"),
 "show_hide": ("Εμφάνιση/απόκρυψη", "Show/hide"),
 "test_connection": ("Έλεγχος σύνδεσης", "Test connection"),
 "testing": ("Έλεγχος…", "Testing…"),
 "test_ok": ("Η σύνδεση λειτουργεί · πάροχος: %1$s", "Connection works · provider: %1$s"),
 "set_packs": ("Πακέτα γλωσσών", "Language packs"),
 "wifi_only": ("Λήψεις μόνο μέσω Wi-Fi", "Download on Wi-Fi only"),
 "wifi_only_desc": ("Αποφυγή χρέωσης δεδομένων κινητής", "Avoid mobile data charges"),
 "set_speech": ("Ομιλία", "Speech"),
 "speech_rate": ("Ταχύτητα εκφώνησης: %1$s×", "Speech rate: %1$s×"),
 "auto_speak": ("Αυτόματη εκφώνηση στη συνομιλία", "Auto-speak in conversation"),
 "auto_speak_desc": ("Η μετάφραση διαβάζεται φωναχτά στον συνομιλητή", "The translation is read aloud to the other person"),
 "save_history": ("Αποθήκευση ιστορικού", "Save history"),
 "save_history_desc": ("Οι μεταφράσεις αποθηκεύονται μόνο στη συσκευή", "Translations are stored only on this device"),
 "about_version": ("Smart Translator Pro · έκδοση %1$s", "Smart Translator Pro · version %1$s"),
 # Πακέτα
 "packs_translation": ("Μετάφραση", "Translation"),
 "packs_ocr": ("OCR κάμερας", "Camera OCR"),
 "packs_translation_desc": ("Πακέτα offline μετάφρασης ML Kit (~30 MB το καθένα). Εγκατεστημένα: %1$d", "ML Kit offline translation packs (~30 MB each). Installed: %1$d"),
 "packs_ocr_desc": ("Λατινικά, Κινέζικα, Ιαπωνικά, Κορεατικά και Χίντι αναγνωρίζονται χωρίς πακέτο. Για τις παρακάτω γλώσσες χρειάζεται πακέτο Tesseract.", "Latin script, Chinese, Japanese, Korean and Hindi work without a pack. The languages below need a Tesseract pack."),
 "pack_builtin": ("Ενσωματωμένο", "Built in"),
 "pack_installed": ("Εγκατεστημένο", "Installed"),
 "pack_not_installed": ("Δεν έχει εγκατασταθεί", "Not installed"),
 "pack_downloading": ("Λήψη…", "Downloading…"),
 "delete_pack_title": ("Διαγραφή πακέτου", "Delete pack"),
 "delete_pack_text": ("Να διαγραφεί το πακέτο για %1$s; Μπορείτε να το κατεβάσετε ξανά.", "Delete the pack for %1$s? You can download it again."),
}

def esc(s):
    s = escape(s).replace("'", "\\'").replace('"', '\\"')
    if s.startswith("@") or s.startswith("?"):
        s = "\\" + s
    return s

def write(path, idx):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Παράγεται από tools/gen_strings.py -->\n<resources>\n')
        for k, v in S.items():
            extra = ' translatable="false"' if k == "app_name" and idx == 0 else ""
            f.write(f'    <string name="{k}"{extra}>{esc(v[idx])}</string>\n')
        f.write('</resources>\n')

root = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/res"
write(f"{root}/values/strings.xml", 0)
d = dict(S); 
S.pop("app_name")  # το app_name δεν μεταφράζεται
write(f"{root}/values-en/strings.xml", 1)
S.clear(); S.update(d)
print(len(d), "strings")
