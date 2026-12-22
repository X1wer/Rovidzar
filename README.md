# Rövidzár

[English version](README.en.md)

Elrejti a **Shortokat** a hivatalos YouTube-appban, Androidon: a főoldalon és a feliratkozásoknál letakarja a
Shorts-sávot, letakarja a lenti Shorts gombot, és ha mégis megnyílik egy Short, azonnal visszalép belőle. A
YouTube-appot nem módosítja, bejelentkezve is működik.

> **Letöltés:** az aláírt APK a [kiadások oldalán](https://github.com/X1wer/Rovidzar/releases/latest) érhető el
> (`Rovidzar-<verzió>.apk`, mellette `SHA256SUMS`). A [RepoShelf](https://github.com/X1wer/reposhelf) alkalmazás
> katalógusába is felkerül. A GitHub Actions csak tesztel és **debug APK-t** készít; a kiadás aláírása a repón kívül
> történik.

## Hogyan működik?

- A Rövidzár egy **kisegítő szolgáltatás** (accessibility service). Az Android csak a YouTube-app
  (`com.google.android.youtube`) eseményeit adja át neki, más appokat nem lát.
- A YouTube képernyőjének felépítéséből (ugyanabból, amit a képernyőolvasók is használnak) ismeri fel a Shortokat: a
  főoldal és a feliratkozások listájában a Shorts-sorokat és a sáv címsorát, a lenti Shorts gombot és a Shorts-lejátszót.
- A Shorts-sorok helyére **a YouTube háttérszínével megegyező lapot** tesz: a hely üresnek látszik, a görgetés átmegy
  rajta, görgetés közben a lap együtt mozog a listával. A YouTube saját üzenetsávját és a minilejátszót nem takarja le.
- A feliratkozásoknál a **„Videók” szűrőt** választja ki (ha a YouTube kínál ilyet), így ott Short meg sem jelenik.
  Látogatásonként egyszer: ha utána másik szűrőt választasz, azt meghagyja.
- Ha mégis megnyílik egy Short (például egy kapott linkről), **visszalép** belőle.
- Kitörölni semmit nem tud a YouTube-appból, csak letakarni. A YouTube felületének változásai elronthatják a
  felismerést; ilyenkor új verzió jön (a RepoShelf frissíti).

## Beállítások

Egyszerű, nagy betűs képernyő, magyarul és angolul (a telefon nyelvét követi):

- **Shortok elrejtése** – főkapcsoló (a lehúzható gyorsbeállítások közé is felvehető „Rövidzár” csempeként).
- **Mit rejtsen el?** – Főoldal, Feliratkozások, „Videók” szűrő, Shorts-lejátszó (visszalépés), Shorts gomb, és
  ha kéred, a keresési találatok is (ez alapból ki van kapcsolva).
- **A takarás** – színe: mint a telefon (világos vagy sötét), mindig világos, mindig sötét; „Shorts elrejtve” felirat
  a letakart helyen (alapból nincs).

## Bekapcsolás

1. Telepítsd (RepoShelfből vagy a kiadások oldaláról), és nyisd meg. Az első képernyő elmondja, mire kell az engedély.
2. Koppints a **Beállítások megnyitása** gombra: **Kisegítő lehetőségek → Letöltött / Telepített alkalmazások →
   Rövidzár**, és kapcsold be. Az Android erős figyelmeztetéssel kérdez rá, mert ez az engedély nagy hozzáférést ad.
3. **Android 13-tól**, ha a kapcsoló szürke vagy nem engedi: nyisd meg az **Alkalmazásinfót** (az appban van rá gomb),
  koppints a jobb felső **⋮** gombra, válaszd a **Korlátozott beállítások engedélyezése** lehetőséget, és próbáld újra.
4. Nyisd meg a YouTube-ot. A YouTube a kisegítő szolgáltatás észlelésekor egyszer felajánlhatja a saját „kisegítő
   vezérlőit” a lejátszóhoz – ez a YouTube kérdése, nyugodtan elvetheted.

## Adatvédelem

- **Nincs internet-engedély** (és semmilyen más engedély sem), nincs reklám, analitika vagy fiók.
- Amit a YouTube képernyőjén lát, azt csak az adott pillanatban használja a Shortok megtalálására: **semmit nem ment
  el, nem naplóz és nem küld el**. A néhány kapcsoló állása is csak a telefonon van, biztonsági mentésbe sem kerül.
- A forráskód nyilvános, bárki ellenőrizheti.

## Amit nem csinál

Csak elrejt és letakar. Reklámot nem tilt, videót nem tölt le és nem rögzít, a YouTube-appot nem módosítja, és nem
saját YouTube-kliens.

## Fejlesztés

- Kotlin + Jetpack Compose, `minSdk` 24 (Android 7.0), `targetSdk` 36. Csomagnév: `hu.ulpifex.rovidzar`.
- A felismerés (`detect/ShortsDetector.kt`) Android nélküli Kotlin; a JVM-tesztek a valódi YouTube-app (21.18)
  képernyőfájának **anonimizált** mintáin futnak (`app/src/test/resources/fixtures`, készítésük:
  `tools/sanitize_dump.py`).
- Build és tesztek: `./gradlew testDebugUnitTest lintDebug assembleDebug`. A release aláírása csak környezeti
  változókból történik (`RELEASE_KEYSTORE_FILE`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`,
  `RELEASE_KEY_PASSWORD`); nélkülük az APK aláíratlan marad.

## Licenc

[GPL-3.0](LICENSE). A YouTube a Google LLC védjegye. A Rövidzár független, nem hivatalos alkalmazás; a Google-höz és
a YouTube-hoz nincs köze.
