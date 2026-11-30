# Ρύθμιση API / backend (online μετάφραση)

Η εφαρμογή **δεν** περιέχει κανένα κλειδί API. Μιλά μόνο με το δικό σας backend (Cloudflare Worker στον
φάκελο `worker/`), που κρατά το κλειδί του παρόχου ως κρυπτογραφημένο secret.

```
Κινητό ──HTTPS + X-App-Token──▶ Worker (κλειδί DeepL/Google ως secret) ──▶ DeepL / Google / LibreTranslate
```

## 1. Κλειδί παρόχου (διαλέξτε ένα)
| Πάροχος | Πού | Σημειώσεις |
|---|---|---|
| **DeepL** (προτείνεται) | deepl.com/pro-api → «DeepL API Free» | 500.000 χαρακτήρες/μήνα δωρεάν· τα δωρεάν κλειδιά τελειώνουν σε `:fx` |
| **Google Cloud Translation** | console.cloud.google.com → ενεργοποίηση «Cloud Translation API» → Credentials → API key | 500.000 χαρ./μήνα δωρεάν· περιορίστε το κλειδί μόνο στο Translation API |
| **LibreTranslate** | δικός σας server ή libretranslate.com (με κλειδί) | ανοιχτό λογισμικό |

Το DeepL δεν υποστηρίζει όλες τις 59 γλώσσες· ορίστε `FALLBACK_PROVIDER=google` (και κλειδί Google) για να
καλύπτονται αυτόματα οι υπόλοιπες. Χωρίς fallback, οι μη υποστηριζόμενες γλώσσες μεταφράζονται offline (λειτουργία «Αυτόματα»).

## 2. Ανέβασμα του Worker (δωρεάν λογαριασμός Cloudflare)
```bash
cd worker
npm install
npx wrangler login
npx wrangler secret put DEEPL_API_KEY      # επικολλήστε το κλειδί
npx wrangler secret put APP_TOKEN          # ένας τυχαίος μακρύς κωδικός, π.χ. από: openssl rand -hex 24
npx wrangler deploy
```
Θα εμφανιστεί διεύθυνση όπως `https://smart-translator.<λογαριασμός>.workers.dev`.

Για Google: στο `wrangler.toml` βάλτε `PROVIDER = "google"` και `npx wrangler secret put GOOGLE_API_KEY`.
Για LibreTranslate: `PROVIDER = "libre"`, `LIBRE_URL = "https://..."` (+ `LIBRE_API_KEY` αν χρειάζεται).

Χωρίς τερματικό: Cloudflare Dashboard → Workers → Create → επικόλληση του `src/index.js` →
Settings → Variables: `PROVIDER` (text), `DEEPL_API_KEY` και `APP_TOKEN` (**Encrypt**).

## 3. Έλεγχος
```bash
curl https://smart-translator.<λογαριασμός>.workers.dev/v1/health -H "X-App-Token: <APP_TOKEN>"
# {"ok":true,"provider":"deepl","version":"1.0.0"}
curl -X POST https://.../v1/translate -H "Content-Type: application/json" -H "X-App-Token: <APP_TOKEN>" \
     -d '{"text":"Καλημέρα","source":"auto","target":"en"}'
# {"translatedText":"Good morning","detectedSource":"el","provider":"deepl"}
```

## 4. Στην εφαρμογή
Ρυθμίσεις → **Server μετάφρασης**: διεύθυνση + κλειδί εφαρμογής → Αποθήκευση → **Έλεγχος σύνδεσης**.

## API
| Μέθοδος | Διαδρομή | Σώμα / απάντηση |
|---|---|---|
| GET | `/v1/health` | `{ok, provider, version}` |
| POST | `/v1/translate` | `{text, source:"auto"\|κωδικός, target}` → `{translatedText, detectedSource, provider}` |

Σφάλματα: `401` λάθος APP_TOKEN · `429` όριο παρόχου · `400` μη έγκυρο αίτημα/γλώσσα · `413` > 5000 χαρακτήρες ·
`502` πρόβλημα παρόχου (π.χ. λάθος κλειδί) · `500` ο πάροχος δεν έχει ρυθμιστεί.
Η εφαρμογή τα δείχνει ως κατανοητά μηνύματα και, στη λειτουργία «Αυτόματα», σε προβλήματα δικτύου/παρόχου
συνεχίζει offline.

## Ασφάλεια
- Το κλειδί του παρόχου δεν υπάρχει στο APK ούτε στο repository.
- Το `APP_TOKEN` περιορίζει ποιος χρησιμοποιεί τον Worker· αν διαρρεύσει, αλλάξτε το (`wrangler secret put APP_TOKEN`).
- Μόνο HTTPS (η εφαρμογή απορρίπτει http://).
- Για επιπλέον προστασία: Cloudflare → Security → WAF → Rate limiting rule στο `/v1/translate`.
