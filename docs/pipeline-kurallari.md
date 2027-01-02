# İlanGuard – Pipeline Kuralları

Bu doküman pipeline'ın uyduğu kuralları yazılı olarak tanımlar: hangi aşama neyi doğrular, bir aşama ne zaman başarısız sayılır, başarısızlıkta ne olur ve hatalar nerede raporlanır.

Pipeline tanımı: [`.github/workflows/ci-cd.yml`](../.github/workflows/ci-cd.yml)

## 1. Temel kurallar

| # | Kural | Nasıl sağlanır |
|---|---|---|
| P1 | Her `git push`, hangi dalda olursa olsun, pipeline'ı tetikler. | `on: push` |
| P2 | Aşamalar sabit sırayla çalışır: Build → Unit Test → Integration Test → E2E Test → AI Agent Test → Deploy. | Her aşama bir öncekine `needs` ile bağlıdır |
| P3 | Bir aşama başarısız olursa sonraki aşamalar çalıştırılmaz. | `needs` zinciri: önceki iş başarısızsa sonraki atlanır |
| P4 | Deploy yalnızca `main` dalında ve önceki beş aşamanın tümü başarılıysa yapılır. | Deploy işinin `needs` ve `if` koşulları |
| P5 | Canlı ortama çıkmanın tek yolu pipeline'dır. | Render kendiliğinden deploy etmez; deploy yalnızca pipeline'ın çağırdığı hook ile başlar |
| P6 | Deploy, canlı ortamın yeni commit'i çalıştırdığı doğrulanmadan başarılı sayılmaz. | `scripts/dogrula.sh`: sürüm, sağlık, arayüz ve veri denetimi |
| P7 | Her koşu raporlanır; başarısızlıkta hangi aşamanın, hangi testin, neden başarısız olduğu görünür. | Test raporları, ajan raporu, artifact'ler ve koşu sonundaki "Pipeline Raporu" |
| P8 | Gizli bilgiler depoda bulunmaz. | API anahtarı ve deploy adresi GitHub gizli anahtarlarıdır; veritabanı parolasını Render üretir |

## 2. Aşamalar ve kalite kapıları

| # | Aşama | Ne çalışır | Aşama ne zaman başarısız olur |
|---|---|---|---|
| 1 | Build | Kod ve testler derlenir, çalıştırılabilir jar üretilir. | Derleme hatası |
| 2 | Unit Test | Birim testleri (JUnit, Mockito); veritabanı ve Docker gerekmez. | Bir test başarısızsa **ya da** iş kuralları paketinin satır kapsamı %90'ın altındaysa |
| 3 | Integration Test | Gerçek HTTP isteği → denetleyici → servis → kurallar → gerçek PostgreSQL (Testcontainers). | Bir test başarısızsa |
| 4 | E2E Test | Selenium ile gerçek tarayıcıda (headless Chrome) kullanıcı senaryoları. | Bir senaryo başarısızsa |
| 5 | AI Agent Test | Dil modeli gereksinimlerden senaryo üretir; senaryolar uygulamaya karşı çalıştırılır; geçemeyenler loglarla incelenir. | Uygulama `5xx` dönerse, logunda hata varsa, bir senaryo uygulama hatası ortaya çıkarırsa ya da dil modeline ulaşılamazsa ([ayrıntı](ai-ajan.md#4-aşama-ne-zaman-başarısız-olur)) |
| 6 | Deploy | Docker imajı oluşturulur, konteynerde doğrulanır, kayıt defterine gönderilir, canlıya deploy edilir, canlı ortam doğrulanır. | İmaj doğrulanamazsa, deploy isteği kabul edilmezse ya da canlı ortam 15 dakika içinde yeni commit'i çalıştırmazsa ([ayrıntı](deploy.md)) |

Her aşama kendi işinde, temiz bir çalışma alanında çalışır; bir aşamanın çıktısı diğerinin sonucunu etkilemez.

## 3. Başarısızlıkta ne olur

1. **Pipeline durur.** Başarısız aşamadan sonraki aşamalar "çalıştırılmadı" olarak görünür.
2. **Deploy yapılmaz.** Canlı ortamda önceki sürüm yayında kalır. Başarısızlık Deploy aşamasının kendisindeyse: imaj doğrulanamadıysa canlıya hiçbir şey gönderilmez; yeni sürüm canlıda açılamadıysa Render eski sürümü yayında tutar.
3. **Başarısızlık raporlanır** (bkz. 4. bölüm). GitHub ayrıca, bildirim ayarı açıksa, başarısız koşuyu gönderen kişiye e-postayla haber verir.
4. **Düzeltme yeni bir commit'tir.** Geliştirici raporu okur, hatayı düzeltir ve gönderir; pipeline baştan çalışır. Testleri atlayarak ya da elle deploy ederek ilerlenmez.
5. **Hata canlıya çıktıktan sonra fark edilirse** önceki imaja dönülür ([geri alma](deploy.md#7-geri-alma)).

## 4. Hatalar nerede raporlanır

| Ne | Nerede |
|---|---|
| Hangi aşamanın başarısız olduğu, pipeline'ın nerede durduğu, deploy yapılıp yapılmadığı | Koşunun özet sayfası: **Pipeline raporu** |
| Başarısız testin adı ve hata mesajı | **Unit Test Raporu**, **Integration Test Raporu**, **E2E Test Raporu**, **AI Agent Test Raporu** (her testin adı Türkçe ve başında sınadığı kuralın kimliği var) |
| Kod kapsamı | Unit Test aşamasının özeti; ayrıntısı `unit-test-raporlari` artifact'inde |
| E2E başarısızlığında tarayıcının ekran görüntüsü ve sayfanın HTML'i | `e2e-ekran-goruntuleri` artifact'i |
| Ajanın ürettiği senaryolar, çalıştırma sonuçları, geçemeyen senaryonun isteği, yanıtı, logları ve olası nedeni | Koşunun özet sayfası: **Yapay zekâ test ajanı**; tamamı `ai-agent-raporu` artifact'inde |
| Deploy'un sonucu: hangi commit, hangi imaj, hangi doğrulamalar | Koşunun özet sayfası: **Deploy başarılı** tablosu ya da hatanın açıklaması |
| Ham test raporları | `unit-test-raporlari`, `integration-test-raporlari`, `e2e-test-raporlari` artifact'leri |
