# Οδηγίες εγκατάστασης – Smart Translator Pro

## 1. Εγκατάσταση του APK στο κινητό
1. Ανοίξτε στο κινητό τη σελίδα **Releases** του repository και κατεβάστε το `SmartTranslatorPro-1.0.N.apk`
   (ή από το tab **Actions** → τελευταίο build → *Artifacts*).
2. Ανοίξτε το αρχείο. Αν ζητηθεί, επιτρέψτε «Εγκατάσταση άγνωστων εφαρμογών» για τον browser/Αρχεία.
3. Απαιτήσεις: Android 8.0 (API 26) ή νεότερο. Για αναγνώριση ομιλίας χρειάζεται η εφαρμογή Google
   (ή άλλη υπηρεσία αναγνώρισης)· για φωνές TTS η «Υπηρεσία ομιλίας Google» ή αντίστοιχη.

## 2. Πρώτη χρήση
- **Offline**: Ρυθμίσεις → Πακέτα γλωσσών → κατεβάστε π.χ. Ελληνικά (τα Αγγλικά είναι ενσωματωμένα).
- **Online**: χρειάζεται backend – δείτε [API_SETUP.md](API_SETUP.md). Μετά: Ρυθμίσεις → Server μετάφρασης →
  διεύθυνση + κλειδί εφαρμογής → «Αποθήκευση» → «Έλεγχος σύνδεσης».
- **Κάμερα για ελληνικό κείμενο**: στην οθόνη Κάμερα, με γλώσσα κειμένου «Ελληνικά», πατήστε «Λήψη» στο πακέτο OCR (~1,5 MB).
- Οι άδειες κάμερας και μικροφώνου ζητούνται τη στιγμή που χρειάζονται. Αν τις αρνηθείτε, η εφαρμογή
  δείχνει κουμπί για τις ρυθμίσεις του συστήματος· η συλλογή φωτογραφιών λειτουργεί χωρίς άδεια κάμερας.

## 3. Σταθερό κλειδί υπογραφής (για αναβαθμίσεις)
Κάθε νέα έκδοση εγκαθίσταται «πάνω» στην προηγούμενη μόνο αν είναι υπογεγραμμένη με το **ίδιο** κλειδί.
Στο repository: **Settings → Secrets and variables → Actions → New repository secret**, προσθέστε:

| Secret | Τιμή |
|---|---|
| `STP_KEYSTORE_BASE64` | το περιεχόμενο του `keystore.base64.txt` |
| `STP_KEYSTORE_PASSWORD` | από το `SECRETS.txt` |
| `STP_KEY_ALIAS` | `smarttranslator` |
| `STP_KEY_PASSWORD` | από το `SECRETS.txt` |

Χωρίς αυτά, το CI υπογράφει με **προσωρινό** κλειδί (το APK εγκαθίσταται κανονικά, αλλά η επόμενη έκδοση
θα θέλει απεγκατάσταση της προηγούμενης). Φυλάξτε το `.jks` και τους κωδικούς· **μην** τα ανεβάσετε στο repository.

Προαιρετικά: **Variables → `STP_BACKEND_URL`** = η διεύθυνση του Worker, ώστε να είναι προσυμπληρωμένη στην εφαρμογή.

## 4. Build από τον κώδικα (Android Studio)
1. Android Studio Ladybug (2024.2) ή νεότερο, JDK 17.
2. *File → Open* → τον φάκελο του project. Το Gradle κατεβάζει μόνο του τις βιβλιοθήκες.
3. Debug: ▶ Run. Release: δημιουργήστε `keystore.properties` στη ρίζα:
   ```
   storeFile=/πλήρης/διαδρομή/smarttranslator-release.jks
   storePassword=...
   keyAlias=smarttranslator
   keyPassword=...
   ```
   και τρέξτε `./gradlew assembleRelease` → `app/build/outputs/apk/release/`.
4. Tests: `./gradlew testDebugUnitTest` και για το backend `cd worker && npm test`.
