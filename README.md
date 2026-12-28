# Türkçe Aniyomi / Yuzono Anime Eklentileri

[yuzono/anime-extensions](https://github.com/yuzono/anime-extensions) (`libVersion = "16"`, `AniSource`) formatında geliştirilmiş ve güncellenmiş Türkçe anime eklentileri. Anikku, Animiru ve lib 16 uyumlu Aniyomi çatallarıyla çalışır.

## Eklentiler

| Eklenti | Site | Paket | Sürüm |
| --- | --- | --- | --- |
| **OpenAnime** | `https://openani.me` | `src/tr/openanime` | `16.1` |
| **AnimeciX** | `https://animecix.tv` | `src/tr/animecix` | `16.1` |
| **Anizume** | `https://www.anizume.com` | `src/tr/anizume` | `16.1` |
| **Seicode** | `https://seicode.net` | `src/tr/seicode` | `16.1` |
| **Anizm** | `https://anizm.net` | `src/tr/anizm` | `16.55` |

## Kurulum

Animiru / Anikku / Aniyomi'de **Ayarlar → Gözat → Eklenti depoları → Ekle** ve şu adresi gir:

```
https://raw.githubusercontent.com/nulldistrict/aniyomi-tr-extensions/repo/index.min.json
```

Ardından **Gözat → Eklentiler** sekmesinden istediğin eklentiyi yükle. Güncellemeler uygulama içinden gelir.

İmza parmak izi (SHA-256): `949366495bce234f1f44ad436360b388fff642426b781c681ccc7fe9dcc07a5b`

### Manga (Mihon)

**Mihon → Ayarlar → Gözat → Eklenti depoları → Ekle**:

```
https://raw.githubusercontent.com/nulldistrict/aniyomi-tr-extensions/repo-manga/index.pb
```

| Eklenti | Site | Paket |
| --- | --- | --- |
| **Tortuga Ceviri** | `https://tortugaceviri.com` | `manga/src/tr/tortugaceviri` |
| **MangaciX** | `https://mangacix.net` | `manga/src/tr/mangacix` |

Manga eklentileri [keiyoushi/extensions-source](https://github.com/keiyoushi/extensions-source) üzerinde derlenir; paket adları ve source ID'leri aynı olduğundan Keiyoushi sürümünü kaldırıp bunu kurduğunda kütüphanen korunur.

## Öne Çıkanlar

- **OpenAnime**: Resmi `api.openani.me` API'si, yerel `Gateway-Token` (`HMAC-SHA256`), sezon/film desteği, fansub bazlı hoster listesi, opening/ending skip-time ve kalite/başlık/fansub tercihleri.
- **AnimeciX**: `animecix.tv/secure/*` JSON API'si, çoklu sezon desteği ve `tau-video.xyz` üzerinden doğrudan MP4 çözümleme (`1080p`/`720p`/`480p`/`360p` kalite sıralama).
- **Anizume**: Ana sayfa, `/api/search`, detay, bölüm ve video ayrıştırma.
- **Seicode**: `seicode` JSON API'si ile popüler, son eklenenler, arama, bölüm ve kalite tercihi.
- **Anizm**: `anizm.net` v3 HTML seçicileri, `/bolum/{ep}/cevirmen/{id}` JSON çevirmen API'si, `302` yönlendirme düzeltmesi (`await()`) ve **Beta Player** (`pl.puffytr.tr`) HLS desteği.

## Derleme

Eklentileri bir `yuzono/anime-extensions` deposunun `src/tr/` dizinine kopyalayıp Gradle ile derleyebilirsiniz:

```bash
cp -r src/tr/* /yol/anime-extensions/src/tr/
cd /yol/anime-extensions
./gradlew :src:tr:openanime:assembleDebug \
          :src:tr:animecix:assembleDebug \
          :src:tr:anizume:assembleDebug \
          :src:tr:seicode:assembleDebug \
          :src:tr:anizm:assembleDebug
```

Çıktı APK dosyaları:
`src/tr/<eklenti>/build/outputs/apk/debug/aniyomi-tr.<eklenti>-v16.<surum>-debug.apk`

## Yayınlama

`main` dalına `src/` veya `scripts/` altında bir değişiklik push edildiğinde GitHub Actions (`.github/workflows/publish.yml`) eklentileri derleyip `repo` dalını otomatik günceller. İmza anahtarı repo secret'larında (`SIGNING_KEY`, `ALIAS`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD`) durur.

Yerelde aynı işi `scripts/release.sh [anime|manga]` yapar: eklentileri release anahtarıyla derler, `repo` dalındaki `index.min.json`, `index.pb`, `repo.json`, `apk/` ve `icon/` dosyalarını yeniden üretir ve push eder. Anahtar ve parolalar depoda değil, `~/.config/aniyomi-signing/` altında durur (`signingkey.jks` + `env`).
