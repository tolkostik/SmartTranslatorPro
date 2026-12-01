# Smart Translator Pro

Εφαρμογή μετάφρασης για Android (Kotlin + Jetpack Compose) με ελληνική διεπαφή.

| Λειτουργία | Υλοποίηση |
|---|---|
| Online μετάφραση | Δικό σας backend (Cloudflare Worker, φάκελος `worker/`) → DeepL / Google Cloud Translation / LibreTranslate. Το κλειδί του παρόχου μένει **μόνο** στον server. |
| Offline μετάφραση | ML Kit Translation, 59 γλώσσες, πραγματικά πακέτα ~30 MB που κατεβαίνουν/διαγράφονται από την εφαρμογή |
| Αυτόματη αναγνώριση γλώσσας | ML Kit Language ID (στη συσκευή) ή ο πάροχος online |
| Φωνή → κείμενο | Android `SpeechRecognizer` (άδεια μικροφώνου) |
| Κείμενο → φωνή | Android `TextToSpeech`, ρυθμιζόμενη ταχύτητα, εγκατάσταση φωνών |
| Συνομιλία δύο ατόμων | Δύο μικρόφωνα (Α/Β), αυτόματη μετάφραση και εκφώνηση, λειτουργία «πρόσωπο με πρόσωπο» |
| Ζωντανή μετάφραση (διάλεξη/ομιλία) | Συνεχής συνεδρία αναγνώρισης (Android 13+, χωρίς κενά/«μπιπ»), τμηματοποίηση μακριών φράσεων, άμεση μετάφραση στη συσκευή, πηγή: μικρόφωνο **ή ήχος του κινητού** (MediaProjection), **πλωτό παράθυρο υποτίτλων** πάνω από άλλες εφαρμογές (foreground service) |
| Ζωντανή κάμερα (AR) | CameraX ImageAnalysis + ML Kit· η μετάφραση σχεδιάζεται πάνω στο κείμενο, παύση, φακός |
| Κάμερα / φωτογραφία (OCR) | CameraX + ML Kit (Λατινικά, CJK, Devanagari) + Tesseract με κατεβάσιμα πακέτα για Ελληνικά, Κυριλλικά, Αραβικά, Εβραϊκά, Ταϊλανδικά κ.ά. |
| Ιστορικό & αγαπημένα | Room (SQLite) μόνο στη συσκευή, αναζήτηση, διαγραφή |
| Αντιγραφή / κοινοποίηση | Σε κάθε αποτέλεσμα· επίσης «Κοινοποίηση προς» και μενού επιλογής κειμένου άλλων εφαρμογών |
| Θέματα | Σύστημα / Φωτεινό / Σκούρο (Material You σε Android 12+) |
| Γλώσσα εφαρμογής | Ελληνικά / English (επεκτάσιμο, `tools/gen_strings.py`) |

## Δομή
```
app/src/main/java/com/smarttranslator/pro/
  data/            Languages, TranslationRepository (πολιτική online/offline)
    db/            Room: ιστορικό, αγαπημένα
    prefs/         DataStore: ρυθμίσεις
    net/           BackendClient (OkHttp), NetworkMonitor
    offline/       ML Kit μετάφραση & αναγνώριση γλώσσας
    ocr/           ML Kit + Tesseract, διαχείριση πακέτων OCR
    speech/        SpeechRecognizer, TextToSpeech
  ui/              Compose: translate, conversation, camera, history, settings, components, theme
  util/            clipboard/share/μηνύματα σφαλμάτων
worker/            Backend (Cloudflare Worker) + tests
.github/workflows/ CI: tests + υπογεγραμμένο release APK
docs/              Οδηγίες εγκατάστασης, ρύθμισης API, έλεγχος λειτουργιών
```

Δείτε: [docs/INSTALL.md](docs/INSTALL.md) · [docs/API_SETUP.md](docs/API_SETUP.md) · [docs/TEST_REPORT.md](docs/TEST_REPORT.md)
