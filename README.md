# İlanGuard

[![CI/CD Pipeline](https://github.com/ibrahimhalilakgl/ilanguard/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/ibrahimhalilakgl/ilanguard/actions/workflows/ci-cd.yml)

**Otomatik İlan Doğrulama ve Fiyat Anomali Analiz Sistemi**

İlanGuard, araç ilanlarını üç iş kuralına göre otomatik denetleyen bir Spring Boot web uygulamasıdır. Projenin asıl amacı uygulamanın kendisinden çok, onu commit'ten deploy'a kadar otomatik test eden bir CI/CD altyapısı kurmaktır: birim, entegrasyon ve Selenium E2E testlerinin yanında LLM tabanlı bir yapay zekâ test ajanı da pipeline'ın bir aşaması olarak çalışır.

**Canlı ortam:** <https://ilanguard.onrender.com> — `main` dalındaki her başarılı pipeline koşusunun sonunda güncellenir. Ücretsiz planda çalıştığı için bir süre istek almadıysa ilk açılış bir dakika kadar sürebilir.

## Ödev şartları ve karşılıkları

| Ödev şartı | Projedeki karşılığı |
|---|---|
| Java tabanlı web uygulaması | Spring Boot, Thymeleaf, PostgreSQL ([`src/main`](src/main)) |
| Pipeline sırası: Code Commit → Unit Test → Integration Test → E2E Test → AI Agent Test → Deploy | GitHub Actions: [`ci-cd.yml`](.github/workflows/ci-cd.yml); testlerden önce bir derleme aşaması vardır |
| Bir aşama başarısız olursa pipeline durur, deploy yapılmaz, hata raporlanır | Aşamalar birbirine bağlıdır; her koşunun sonunda "Pipeline Raporu" hangi aşamada durulduğunu yazar. Kurallar ve dört test aşamasının her biri için kırmızı koşu kanıtı: [`docs/pipeline-kurallari.md`](docs/pipeline-kurallari.md) |
| Unit Test: JUnit ile birim testleri, başarılı/başarısız raporlama | `*Test` sınıfları; her koşuda "Unit Test Raporu"; iş kuralları için %90 kapsam kapısı |
| Integration Test: katmanlar arası etkileşim, veritabanı ve servis entegrasyonu, API çağrıları | `*IT` sınıfları: gerçek HTTP isteği → servis → gerçek PostgreSQL (Testcontainers) |
| E2E Test: Selenium ile tarayıcı otomasyonu, kullanıcı senaryoları | `*E2E` sınıfları: headless Chrome, sayfa nesneleri, hata anında ekran görüntüsü |
| AI Agent: gereksinimleri analiz edip test senaryosu üretme | [`ScenarioGenerator`](src/test/java/com/ilanguard/aiagent/scenario/ScenarioGenerator.java) |
| AI Agent: mevcut testlerde eksik kalan test durumlarını belirleme | [`GapAnalyzer`](src/test/java/com/ilanguard/aiagent/gaps/GapAnalyzer.java) |
| AI Agent: senaryoları uygulama üzerinde çalıştırma | [`ScenarioExecutor`](src/test/java/com/ilanguard/aiagent/execution/ScenarioExecutor.java) |
| AI Agent: beklenmeyen davranışları tespit etme | [`StepChecker`](src/test/java/com/ilanguard/aiagent/execution/StepChecker.java): beklenti uyuşmazlığı, `5xx` yanıtı, logda hata |
| AI Agent: test sonuçlarını anlamlı şekilde raporlama | [`AgentReport`](src/test/java/com/ilanguard/aiagent/report/AgentReport.java): koşunun özet sayfası ve `ai-agent-raporu` artifact'i |
| AI Agent: hata durumunda logları inceleyip olası nedenleri değerlendirme | [`LogCapture`](src/test/java/com/ilanguard/aiagent/execution/LogCapture.java) ve [`FailureAnalyzer`](src/test/java/com/ilanguard/aiagent/execution/FailureAnalyzer.java) |
| Ücretsiz LLM servisi | Google Gemini API, ücretsiz katman |
| Deploy: otomatik build ve paketleme | Docker imajı ([`Dockerfile`](Dockerfile)), GitHub Container Registry |
| Deploy: test/canlı ortama dağıtım | Render: <https://ilanguard.onrender.com> |
| Deploy sonrası sistemin çalıştığının doğrulanması | [`scripts/dogrula.sh`](scripts/dogrula.sh): yayındaki commit, sağlık, arayüz ve veri denetimi |

## İş kuralları

| Kural | Davranış |
|---|---|
| Yetki belgesi kontrolü | Yetki belgesi kodunun biçimi veya durumu geçersizse ilan reddedilir. |
| Fiyat anomali tespiti | Fiyat, referans piyasa ortalamasından %35'ten fazla saparsa ilan şüpheli olarak işaretlenir ve admin onayına düşer. |
| Veri tutarlılığı | Model yılı, kilometre gibi alanlardaki mantıksız girişler yakalanır. |

Kuralların sınır değerleriyle birlikte tam tanımı: [`docs/gereksinimler.md`](docs/gereksinimler.md)

Yetki belgesi kayıtları ve referans fiyatlar uygulama içindeki örnek verilerdir; resmî bir sisteme bağlantı yoktur.

## CI/CD pipeline

Her `git push` pipeline'ı tetikler. Aşamalar sırayla çalışır; biri başarısız olursa sonrakiler çalışmaz ve uygulama deploy edilmez.

```mermaid
flowchart LR
    A[Code Commit] --> B[Build]
    B --> C[Unit Test]
    C --> D[Integration Test]
    D --> E[E2E Test]
    E --> F[AI Agent Test]
    F --> G[Deploy]
```

| # | Aşama | Araç | Durum |
|---|---|---|---|
| 1 | Build | Maven | ✅ Çalışıyor |
| 2 | Unit Test | JUnit + Mockito, JaCoCo | ✅ Çalışıyor |
| 3 | Integration Test | Spring Boot Test + Testcontainers (PostgreSQL) | ✅ Çalışıyor |
| 4 | E2E Test | Selenium + headless Chrome | ✅ Çalışıyor |
| 5 | AI Agent Test | Gemini API kullanan test ajanı | ✅ Çalışıyor |
| 6 | Deploy | Docker, GitHub Container Registry, Render | ✅ Çalışıyor |

Her test aşamasının sonuçları koşunun özet sayfasında tablo olarak, ayrıntılı raporlar da artifact olarak yayımlanır. Unit Test aşamasında ayrıca bir kalite kapısı vardır: iş kuralları paketinin satır kapsamı %90'ın altına düşerse aşama başarısız olur.

Her koşunun sonunda, başarılı da olsa başarısız da olsa, bir **Pipeline Raporu** yazılır: aşamaların sonucu, pipeline durduysa hangi aşamada durduğu ve deploy yapılıp yapılmadığı.

Pipeline'ın durduğu, dört test aşamasının her biri için bilerek hata konmuş ayrı bir dalda gösterilmiştir (`gosterim/...` dalları; `main` dalına alınmazlar). Kurallar ve bu koşuların bağlantıları: [`docs/pipeline-kurallari.md`](docs/pipeline-kurallari.md)

Pipeline tanımı: [`.github/workflows/ci-cd.yml`](.github/workflows/ci-cd.yml)

## Deploy

Deploy aşaması yalnızca `main` dalında ve önceki tüm aşamalar başarılıysa çalışır:

```mermaid
flowchart LR
    A[Docker imajı oluştur] --> B[İmajı konteynerde doğrula]
    B --> C[Kayıt defterine gönder]
    C --> D[Render'a deploy et]
    D --> E[Canlı ortamı doğrula]
```

Deploy'un başarılı sayılması için canlı ortamın **pipeline'ı tetikleyen commit'i** çalıştırdığı, sağlık ucunun `UP` döndüğü, ana sayfanın açıldığı ve API'nin veritabanından okuduğu doğrulanır. Yeni sürüm açılamazsa eski sürüm yayında kalır ve pipeline kırmızıya döner.

Ayrıntılar, tasarım kararları ve kurulum adımları: [`docs/deploy.md`](docs/deploy.md)

## Yapay zekâ test ajanı

AI Agent Test aşamasında bir dil modeli (Google Gemini) kullanan ajan şunları yapar:

| Adım | Ne yapar |
|---|---|
| Gereksinim analizi | [`docs/gereksinimler.md`](docs/gereksinimler.md) içindeki her kural için test koşullarını (sınır değerleri, eşdeğerlik sınıfları) çıkarır. |
| Senaryo üretimi | Koşulları REST API ve web sayfaları üzerinden çalıştırılabilir senaryolara dönüştürür. |
| Senaryoları çalıştırma | Her senaryoyu, gerçek PostgreSQL ile ayağa kaldırılan uygulamaya gerçek HTTP istekleriyle uygular. |
| Beklenmeyen davranış tespiti | Yanıtı beklentiyle karşılaştırır; ayrıca `5xx` yanıtlarını ve uygulama logundaki hataları arar. |
| Hata analizi | Geçemeyen senaryoda isteği, yanıtı ve o sırada yazılan uygulama loglarını inceleyip olası nedeni bildirir. |
| Eksik test analizi | Her test koşulu için mevcut testlerin kaynak kodunda onu sınayan testi gösterir ya da sınanmadığını bildirir. |
| Raporlama | Sonuçlar koşunun özet sayfasında; her senaryo test raporunda ayrı bir satır. |

Modelin çıktısına körü körüne güvenilmez:

- Üretilen her senaryo kodla denetlenir (kural kimliği, bulgu kodları ve hata kodları dokümanda tanımlı mı, istek izin verilen adrese mi gidiyor); geçemeyen senaryo nedeniyle birlikte modele geri gönderilip düzelttirilir.
- Bir senaryonun geçip geçmediğine model değil kod karar verir.
- `5xx` yanıtı ya da logdaki hata kesin bulgudur; model aksini söylese de aşama başarısız olur.
- Senaryoların beklentilerini de model ürettiği için bir uyuşmazlık senaryonun hatası olabilir. Model bunu öne sürüyorsa dayandığı cümleyi gereksinim dokümanından aynen göstermek zorundadır; gösteremezse aşama başarısız olur.
- Model bir test koşulunun sınandığını söylüyorsa depoda gerçekten bulunan bir testi göstermek zorundadır; kapsam oranını kod hesaplar.

Senaryolar, çalıştırma sonuçları ve modelle yapılan konuşmaların tamamı `ai-agent-raporu` artifact'indedir.

Ayrıntılar: [`docs/ai-ajan.md`](docs/ai-ajan.md)

## Test katmanları

| Katman | Ne doğrulanır | Testler |
|---|---|---|
| Birim (`*Test`) | İş kurallarının sınır değerleri ve denetleyicilerin HTTP sözleşmesi. Servis sahte nesnedir; veritabanı ve Docker gerekmez. | `rules`, `listing`, `api` ve `web` paketlerindeki `*Test` sınıfları |
| Entegrasyon (`*IT`) | Hiçbir parça sahte değildir: gerçek HTTP isteği → denetleyici → servis → kurallar → PostgreSQL (Testcontainers). API uçları ve hata kodları, Flyway göçleri, şema kısıtları ve web sayfaları. | `ListingApiIT`, `ListingServiceIT`, `ReferenceDataIT`, `WebPagesIT`, `ApplicationIT` |
| Uçtan uca (`*E2E`) | Kullanıcı senaryoları gerçek bir tarayıcıda (headless Chrome), çalışan uygulama ve gerçek veritabanı üzerinde. | `ListingSubmissionE2E`, `AdminReviewE2E`, `HomePageE2E`, `ErrorPagesE2E` |

Test adlarının başındaki kimlikler (ör. `K3`, `G3`, `A2`) [`docs/gereksinimler.md`](docs/gereksinimler.md) içindeki kurallarla eşleşir; böylece hangi gereksinimin hangi testle doğrulandığı pipeline raporundan izlenebilir.

### E2E senaryoları

| Senaryo | Tarayıcıda izlenen akış |
|---|---|
| İlan verme → onay | Form doldurulur, ilan hemen onaylanır ve yayındaki ilanlarda görünür. |
| İlan verme → anomali uyarısı | Piyasanın çok altındaki ilan uyarıyla admin onayına düşer, yayınlanmaz. |
| İlan verme → ret | Yetki belgesi geçersiz ilan reddedilir; bulguların hepsi kullanıcıya gösterilir. |
| Admin onayı (ana akış) | Şüpheli ilan verilir → admin bulguyu görüp onaylar → ilan yayına girer. |
| Admin reddi | Admin şüpheli ilanı reddeder; ilan yayına girmez. |
| Eşzamanlı karar | İlan başka bir yerden karara bağlandıysa eski sayfadaki düğme durumu değiştirmez, uyarı gösterilir. |
| Form doğrulama | Eksik form hata mesajlarıyla geri gelir, yazılanlar kaybolmaz; düzeltilince kaydedilir. |
| Zararlı girdi | Başlığa yazılan betik çalışmaz; her sayfada düz metin olarak görünür. |
| Gezinme ve hata sayfaları | Menüyle tüm ekranlara ulaşılır; olmayan ilanın adresi anlaşılır bir hata sayfası gösterir. |

Testler tarayıcıya doğrudan değil sayfa nesneleri (Page Object, `e2e/pages`) üzerinden erişir. Bir senaryo başarısız olursa tarayıcının o anki ekran görüntüsü ve sayfanın HTML'i kaydedilir; pipeline bunları `e2e-ekran-goruntuleri` adıyla artifact olarak yükler.

## Mimari

| Paket | İçerik |
|---|---|
| `com.ilanguard.rules` | İş kuralları. Düz Java sınıflarıdır; Spring'e ve veritabanına bağımlı değildir, bu yüzden birim testleri hiçbir altyapı gerektirmez. |
| `com.ilanguard.listing` | İlan varlığı, deposu ve servisi: ilan gönderme ve admin kararı. |
| `com.ilanguard.reference` | Yetki belgesi kayıtları ve referans fiyatlar; kuralların ihtiyaç duyduğu veriyi veritabanından sağlar. |
| `com.ilanguard.api` | REST API: ilan gönderme, listeleme ve admin kararı. |
| `com.ilanguard.web` | Web arayüzü: ilan listesi, ilan formu, ilan ayrıntısı ve admin onay ekranı. |

Veritabanı PostgreSQL'dir. Şema ve örnek veriler Flyway ile kurulur (`src/main/resources/db/migration`).

Yapay zekâ test ajanı uygulamanın parçası değildir; test kodunun içinde, `src/test/java/com/ilanguard/aiagent` altındadır ve uygulamanın jar dosyasına ya da Docker imajına girmez.

## Dokümanlar

| Doküman | İçerik |
|---|---|
| [`docs/gereksinimler.md`](docs/gereksinimler.md) | Fonksiyonel gereksinimler: kimliği olan kurallar, sınır değerleri, API sözleşmesi. Testler ve ajanın senaryoları bu dokümana dayanır. |
| [`docs/pipeline-kurallari.md`](docs/pipeline-kurallari.md) | Pipeline'ın yazılı kuralları, kalite kapıları, hataların nerede raporlandığı ve dört test aşaması için kırmızı koşu kanıtları. |
| [`docs/ai-ajan.md`](docs/ai-ajan.md) | Yapay zekâ test ajanı: akış, modelin çıktısının nasıl denetlendiği, aşamanın ne zaman başarısız olduğu, ajanın bugüne kadar ortaya çıkardıkları. |
| [`docs/deploy.md`](docs/deploy.md) | Docker imajı, canlı ortam, deploy'un doğrulanması, geri alma. |

## Ekranlar ve API

| Adres | İçerik |
|---|---|
| `/listings` | Yayındaki ilanlar |
| `/listings/new` | İlan formu |
| `/listings/{id}` | İlanın durumu ve bulguları |
| `/admin` | Onay bekleyen ilanlar ve admin kararı |
| `/api/listings` | REST API |

API uçları, hata kodları ve girdi doğrulama kuralları [`docs/gereksinimler.md`](docs/gereksinimler.md) içinde tanımlıdır. Örnek istek:

```bash
curl -X POST http://localhost:8080/api/listings \
  -H "Content-Type: application/json" \
  -d '{"title":"2022 Renault Clio","licenseCode":"3400123","brand":"Renault","model":"Clio","modelYear":2022,"mileageKm":60000,"price":500000}'
```

Bu ilan piyasa ortalamasının çok altında olduğu için `FLAGGED` durumuyla ve `PRICE_SUSPICIOUSLY_LOW` bulgusuyla döner.

## Yerelde çalıştırma

Gereksinimler: Java 21, Maven 3.9+, Docker (veritabanı için), E2E testleri için Google Chrome.

```bash
mvn spring-boot:test-run                 # uygulama: http://localhost:8080 (Docker'da geçici bir PostgreSQL ile)
mvn test                                 # birim testleri
mvn verify -DskipUnitTests=true          # entegrasyon testleri (Docker gerekir)
mvn verify -DskipUnitTests=true -Pe2e    # Selenium E2E testleri (Docker ve Chrome gerekir)
mvn verify -DskipUnitTests=true -Pai-agent   # yapay zekâ test ajanı (Docker ve GEMINI_API_KEY ortam değişkeni gerekir)
```

E2E testlerini tarayıcıyı görerek izlemek için komuta `-Dselenium.headless=false` eklenir.

Kalıcı bir veritabanıyla çalıştırmak için bağlantı bilgileri ortam değişkenleriyle verilir: `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`.

Docker imajını yerelde oluşturup denemek için:

```bash
docker build --build-arg APP_COMMIT=deneme -t ilanguard:deneme .
bash scripts/imaj-testi.sh ilanguard:deneme deneme    # imajı PostgreSQL ile çalıştırıp doğrular
```

## Yol haritası

- [x] **1. Proje iskeleti** — Spring Boot, ana sayfa, fiyat anomali kuralı, altı aşamalı pipeline iskeleti
- [x] **2. İş kuralları ve birim testleri** — yetki belgesi doğrulama, veri tutarlılığı, kapsam raporu, pipeline özetinde test sonuçları
- [x] **3. Alan modeli ve veritabanı** — ilan varlığı ve durumları, referans fiyatlar, PostgreSQL, değerlendirme servisi
- [x] **4. Arayüz ve REST API** — ilan listesi, ilan ekleme formu, admin onay ekranı
- [x] **5. Entegrasyon testleri** — Testcontainers ile gerçek PostgreSQL, API uçları
- [x] **6. Selenium E2E senaryoları** — ilan oluşturma, anomali uyarısı, admin onayı
- [x] **7. Docker ve deploy** — imaj oluşturma, bulut ortamına dağıtım, deploy sonrası doğrulama
- [x] **8. AI test ajanı I** — gereksinim analizi, test senaryosu üretimi, eksik test analizi
- [x] **9. AI test ajanı II** — senaryoları çalıştırma, hata tespiti, log analizi, rapor
- [x] **10. Kapanış** — hata durumunda pipeline'ın durduğunun gösterimi, dokümantasyon

## Teknolojiler

Java 21 · Spring Boot 4 · Thymeleaf · PostgreSQL · Flyway · Maven · JUnit · Mockito · JaCoCo · Testcontainers · Selenium · Gemini API · Docker · GitHub Actions · GitHub Container Registry · Render
