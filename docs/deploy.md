# İlanGuard – Deploy

Bu doküman pipeline'ın son aşamasını anlatır: uygulamanın nasıl paketlendiğini, canlı ortama nasıl çıktığını ve deploy'un başarılı olduğunun nasıl doğrulandığını.

## 1. Akış

Deploy aşaması yalnızca `main` dalında ve önceki beş aşama (Build, Unit Test, Integration Test, E2E Test, AI Agent Test) başarılıysa çalışır. Adımları sırayla şunlardır; biri başarısız olursa sonrakiler çalışmaz:

| # | Adım | Ne yapar |
|---|---|---|
| 1 | İmaj oluşturma | [`Dockerfile`](../Dockerfile) iki aşamalıdır: önce Maven ile çalıştırılabilir jar üretilir, sonra yalnızca JRE ve jar içeren küçük bir çalışma imajı hazırlanır. Commit SHA imaja gömülür. |
| 2 | İmaj doğrulama | [`scripts/imaj-testi.sh`](../scripts/imaj-testi.sh) imajı gerçek bir PostgreSQL ile, canlı ortamdaki gibi 512 MB bellek sınırıyla çalıştırır ve çalışan konteyneri doğrular. |
| 3 | Kayıt defteri | Doğrulanan imaj `ghcr.io/ibrahimhalilakgl/ilanguard:<commit>` etiketiyle GitHub Container Registry'ye gönderilir. |
| 4 | Deploy | Render'ın deploy hook'u, tam olarak o commit'in imajıyla çağrılır. |
| 5 | Canlı doğrulama | [`scripts/dogrula.sh`](../scripts/dogrula.sh) canlı adrese karşı çalışır; başarısız olursa pipeline kırmızıya döner. |

Canlı ortamın tanımı (web servisi, veritabanı, ortam değişkenleri) depodaki [`render.yaml`](../render.yaml) dosyasındadır.

## 2. Deploy'un doğrulanması

İmaj doğrulaması (2. adım) ve canlı doğrulama (5. adım) aynı betiği kullanır:

| Kontrol | Nasıl | Neyi kanıtlar |
|---|---|---|
| Sürüm | `/actuator/info` içindeki `app.commit`, pipeline'ı tetikleyen commit ile aynı olana kadar beklenir (canlıda en çok 15 dakika). | Yayındaki sürüm gerçekten yeni sürümdür. |
| Sağlık | `/actuator/health` → `UP` | Uygulama ayakta ve veritabanına bağlı. |
| Arayüz | Ana sayfa açılır. | Web katmanı ve şablonlar çalışıyor. |
| Veri | `/api/reference-prices` 24 kayıt döner. | Flyway göçleri uygulanmış, REST API veritabanından okuyor. |

Sürüm kontrolü bilerek eklenmiştir: yalnızca "sağlık ucu 200 dönüyor" demek yeterli değildir, çünkü deploy başarısız olduğunda **eski sürüm** yayında kalır ve o da 200 döner. Commit eşleşmesi, yayındakinin gerçekten yeni sürüm olduğunu gösterir.

## 3. Tasarım kararları

- **Test edilen imaj ile canlıya çıkan imaj aynıdır.** İmaj bir kez oluşturulur, doğrulanır ve commit SHA etiketiyle saklanır; Render kaynak kodu yeniden derlemez, o imajı çeker.
- **Canlıya çıkmanın tek yolu pipeline'dır.** Render, imaj güncellense de kendiliğinden deploy etmez; deploy yalnızca Deploy aşamasındaki hook çağrısıyla başlar. Testlerden geçmeyen kod canlıya çıkamaz.
- **Başarısız deploy canlıyı bozmaz.** Render yeni sürümü, sağlık ucu 200 dönmeden yayına almaz. Yeni sürüm açılamazsa eski sürüm yayında kalır ve pipeline sürüm kontrolünde zaman aşımına düşerek kırmızıya döner.
- **Gizli bilgiler depoda değildir.** Veritabanı parolası Render tarafından üretilip servise ortam değişkeni olarak verilir; deploy hook adresi GitHub'da gizli anahtar olarak saklanır.
- **Uygulama konteynerde root olarak çalışmaz**; derleme araçları son imajda bulunmaz.

## 4. Bir kerelik kurulum

1. **İmajı herkese açık yapma.** Pipeline `main` dalında ilk kez çalıştığında imaj kayıt defterine gönderilir. GitHub'da *Profil → Packages → ilanguard → Package settings → Change visibility → Public* ile imaj herkese açık yapılır; böylece Render parola olmadan çekebilir.
2. **Render ortamını oluşturma.** Render panelinde *New → Blueprint* ile bu depo seçilir; `render.yaml` içindeki veritabanı ve web servisi oluşturulur.
3. **Deploy hook.** Render'da web servisinin *Settings → Deploy Hook* adresi kopyalanır ve GitHub deposunda *Settings → Secrets and variables → Actions* altında `RENDER_DEPLOY_HOOK_URL` adlı gizli anahtar olarak kaydedilir.
4. **Canlı adres.** Aynı sayfanın *Variables* sekmesinde `APP_URL` adlı değişkene servisin adresi yazılır (ör. `https://ilanguard.onrender.com`).

| Ad | Tür | İçerik |
|---|---|---|
| `RENDER_DEPLOY_HOOK_URL` | Gizli anahtar | Render deploy hook adresi |
| `APP_URL` | Değişken | Canlı ortamın adresi; doğrulama bu adrese karşı yapılır |

## 5. Yerelde deneme

```bash
docker build --build-arg APP_COMMIT=deneme -t ilanguard:deneme .
bash scripts/imaj-testi.sh ilanguard:deneme deneme     # imajı PostgreSQL ile çalıştırıp doğrular
bash scripts/dogrula.sh https://ilanguard.onrender.com <commit-sha>   # canlı ortamı doğrular
```

## 6. Ücretsiz planın sınırları

- Web servisi 15 dakika istek almazsa uykuya geçer; sonraki ilk istek yaklaşık bir dakika sürebilir.
- Ücretsiz PostgreSQL veritabanı oluşturulduktan 30 gün sonra sona erer. Yeniden oluşturulduğunda şema ve örnek veriler Flyway ile kendiliğinden kurulur; yalnızca gönderilmiş ilanlar kaybolur.

## 7. Geri alma

Her commit'in imajı kayıt defterinde kendi etiketiyle durur. Hatalı bir sürüm canlıya çıkarsa Render panelinden önceki deploy'a dönülebilir (*Rollback*) ya da hata `main` dalında düzeltilir; pipeline yeni imajı aynı adımlarla yeniden doğrulayıp deploy eder.
