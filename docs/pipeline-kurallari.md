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

## 5. Kuralların işlediğinin kanıtı

Pipeline'ın gerçekten durduğunu göstermek için dört ayrı dalda uygulamaya bilerek birer hata kondu. Her hata, yalnızca hedeflenen aşamanın yakalayabileceği türden seçildi; böylece her aşamanın kendinden öncekilerin göremediği bir şeyi gördüğü de görülür. Bu dallar `main` dalına alınmaz.

| Durduğu aşama | Dal ve konan hata | Koşu | Ne oldu |
|---|---|---|---|
| 2 · Unit Test | [`gosterim/1-birim-testi-hatasi`](https://github.com/ibrahimhalilakgl/ilanguard/commit/8ac7257): fiyatın alt sınırında `<` yerine `<=` yazıldı | [53323029974](https://github.com/ibrahimhalilakgl/ilanguard/actions/runs/53323029974) | 272 birim testinden 1'i başarısız: sınırdaki fiyat (`650000`) "normal" yerine "şüpheli" sınıflandı. Sonraki dört aşama çalıştırılmadı. |
| 3 · Integration Test | [`gosterim/2-entegrasyon-hatasi`](https://github.com/ibrahimhalilakgl/ilanguard/commit/a2d6d22): referans fiyat sorgusundan büyük/küçük harf duyarsızlığı kaldırıldı | [53323029927](https://github.com/ibrahimhalilakgl/ilanguard/actions/runs/53323029927) | Birim testleri geçti (272/272), çünkü orada veritabanı sorgusu sahte nesnedir. 128 entegrasyon testinden 4'ü başarısız: `RENAULT` / `clio` için referans fiyat bulunamadı. Sonraki üç aşama çalıştırılmadı. |
| 4 · E2E Test | [`gosterim/3-e2e-hatasi`](https://github.com/ibrahimhalilakgl/ilanguard/commit/411f340): admin ekranında "Onayla" ve "Reddet" düğmelerinin adresleri yer değiştirdi | [53323030443](https://github.com/ibrahimhalilakgl/ilanguard/actions/runs/53323030443) | Birim (272/272) ve entegrasyon (128/128) testleri geçti, çünkü onlar düğmeye basmaz, adrese doğrudan istek gönderir. 14 tarayıcı senaryosundan 2'si başarısız: "Onayla"ya basılınca ekranda "İlan reddedildi." çıktı. Ekran görüntüsü ve sayfanın HTML'i `e2e-ekran-goruntuleri` artifact'ine yüklendi. Sonraki iki aşama çalıştırılmadı. |
| 5 · AI Agent Test | [`gosterim/4-ai-ajan-hatasi`](https://github.com/ibrahimhalilakgl/ilanguard/commit/f317a5c): "içinde bulunulan yıl" koda sabit `2026` yazıldı | [53323029359](https://github.com/ibrahimhalilakgl/ilanguard/actions/runs/53323029359) | Birim (272/272), entegrasyon (128/128) ve E2E (14/14) testleri geçti: birim testleri sabit bir saatle çalışır, diğerleri yıldan etkilenmeyen değerler kullanır. Ajan senaryolarını gerçek yıla (2027) göre ürettiği için 44 senaryodan 3'ü uygulama hatası buldu: 2028 model yılı reddedildi, 5 yaşındaki aracın kilometre sınırları yanlış hesaplandı. Deploy çalıştırılmadı. |
| – (karşılaştırma) | `main`, aynı anda gönderilen hatasız sürüm | [53323029748](https://github.com/ibrahimhalilakgl/ilanguard/actions/runs/53323029748) | Altı aşama da başarılı; sürüm canlıya deploy edildi ve doğrulandı. |

Her başarısız koşunun özet sayfasında "Pipeline raporu" durulan aşamayı yazar; örneğin: *Pipeline "3 · Integration Test" aşamasında durdu. Sonraki aşamalar çalıştırılmadı ve uygulama deploy edilmedi.*

Son gösterimdeki hata, testlerde gerçek bir eksiği de ortaya çıkardı: yılın koda sabit yazılmasını hiçbir birim testi yakalamıyordu. Bu eksik `ListingEvaluatorTest#yearDependentRulesMoveWithTheClock` testiyle kapatıldı; aynı hata artık Unit Test aşamasında yakalanır.

### Bu kanıtın sınırı

- Deploy aşaması yalnızca `main` dalında çalışır; gösterim dallarında hata olmasa da çalışmazdı. Bu koşuların gösterdiği, başarısız aşamadan sonraki **test** aşamalarının da çalıştırılmadığıdır. Deploy'un atlanması aynı `needs` zincirinden gelir, ancak `main` dalında bugüne kadar başarısız bir koşu olmadığı için bu durum canlı ortamda ayrıca gözlenmemiştir.
- Deploy aşamasının kendi başarısızlık durumları (yanlış sürüm yayında, veritabanına ulaşılamıyor) doğrulama betiğiyle yerelde denenmiştir; GitHub üzerinde başarısız bir deploy koşusu yoktur.
- GitHub koşu kayıtlarını ve artifact'leri sınırlı bir süre saklar; bağlantılar bu süre dolunca özet sayfasını göstermeye devam eder ama artifact'ler indirilemeyebilir.
