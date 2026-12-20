# Duplikati slika

Web stranica koja pronalazi duplikate slika i briše one lošijeg kvaliteta.

- Prepoznaje iste slike i kad su smanjene, jače kompresovane ili u drugom formatu (JPG, PNG, WebP, HEIC…).
- Zadržava sliku sa najvećom rezolucijom, a ako je rezolucija ista, onu sa većim fajlom (manja kompresija).
- Sve radi u browseru, slike se nigde ne šalju.

## Korišćenje

- **Chrome ili Edge na računaru:** „Izaberi folder“, pa „Obriši označene“ — fajlovi se brišu direktno sa diska.
- **Telefon, Firefox, Safari:** „Izaberi slike“ ili prevucite slike — dobijate spisak duplikata koji možete da kopirate.

Klikom na sliku menjate koja se zadržava. „Strogost poređenja“ pomerite udesno ako propušta duplikate, ulevo ako spaja slike koje samo liče.

## Android aplikacija

Na Android telefonu aplikacija briše duplikate direktno iz galerije (u otpad, mogu da se vrate 30 dana).

**[Preuzmi DuplikatiSlika.apk](https://github.com/srdjan89np/duplikati-slika/releases/download/android/DuplikatiSlika.apk)**

Kod je u folderu `android/` (Kotlin, Jetpack Compose). GitHub Actions automatski pravi novi APK posle svake izmene u tom folderu.

## Objavljivanje na GitHub Pages

1. Napravite novi repozitorijum (npr. `duplikati-slika`) i ubacite `index.html`.
2. Settings → Pages → Branch: `main`, folder `/ (root)` → Save.
3. Stranica je na `https://srdjan89np.github.io/duplikati-slika/`.
