# İlanGuard

[![CI/CD Pipeline](https://github.com/ibrahimhalilakgl/ilanguard/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/ibrahimhalilakgl/ilanguard/actions/workflows/ci-cd.yml)

**Otomatik İlan Doğrulama ve Fiyat Anomali Analiz Sistemi**

İlanGuard, araç ilanlarını üç iş kuralına göre otomatik denetleyen bir Spring Boot web uygulamasıdır. Projenin asıl amacı uygulamanın kendisinden çok, onu commit'ten deploy'a kadar otomatik test eden bir CI/CD altyapısı kurmaktır: birim, entegrasyon ve Selenium E2E testlerinin yanında LLM tabanlı bir yapay zekâ test ajanı da pipeline'ın bir aşaması olarak çalışır.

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
| 4 | E2E Test | Selenium + headless Chrome | ✅ Çalışıyor (kullanıcı senaryoları eklenecek) |
| 5 | AI Agent Test | LLM tabanlı test ajanı | 🚧 Yer tutucu |
| 6 | Deploy | Docker | 🚧 Yer tutucu |

Her test aşamasının sonuçları koşunun özet sayfasında tablo olarak, ayrıntılı raporlar da artifact olarak yayımlanır. Unit Test aşamasında ayrıca bir kalite kapısı vardır: iş kuralları paketinin satır kapsamı %90'ın altına düşerse aşama başarısız olur.

Pipeline tanımı: [`.github/workflows/ci-cd.yml`](.github/workflows/ci-cd.yml)

## Test katmanları

| Katman | Ne doğrulanır | Testler |
|---|---|---|
| Birim (`*Test`) | İş kurallarının sınır değerleri ve denetleyicilerin HTTP sözleşmesi. Servis sahte nesnedir; veritabanı ve Docker gerekmez. | `rules`, `listing`, `api` ve `web` paketlerindeki `*Test` sınıfları |
| Entegrasyon (`*IT`) | Hiçbir parça sahte değildir: gerçek HTTP isteği → denetleyici → servis → kurallar → PostgreSQL (Testcontainers). API uçları ve hata kodları, Flyway göçleri, şema kısıtları ve web sayfaları. | `ListingApiIT`, `ListingServiceIT`, `ReferenceDataIT`, `WebPagesIT`, `ApplicationIT` |

Test adlarının başındaki kimlikler (ör. `K3`, `G3`, `A2`) [`docs/gereksinimler.md`](docs/gereksinimler.md) içindeki kurallarla eşleşir; böylece hangi gereksinimin hangi testle doğrulandığı pipeline raporundan izlenebilir.

## Mimari

| Paket | İçerik |
|---|---|
| `com.ilanguard.rules` | İş kuralları. Düz Java sınıflarıdır; Spring'e ve veritabanına bağımlı değildir, bu yüzden birim testleri hiçbir altyapı gerektirmez. |
| `com.ilanguard.listing` | İlan varlığı, deposu ve servisi: ilan gönderme ve admin kararı. |
| `com.ilanguard.reference` | Yetki belgesi kayıtları ve referans fiyatlar; kuralların ihtiyaç duyduğu veriyi veritabanından sağlar. |
| `com.ilanguard.api` | REST API: ilan gönderme, listeleme ve admin kararı. |
| `com.ilanguard.web` | Web arayüzü: ilan listesi, ilan formu, ilan ayrıntısı ve admin onay ekranı. |

Veritabanı PostgreSQL'dir. Şema ve örnek veriler Flyway ile kurulur (`src/main/resources/db/migration`).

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
```

Kalıcı bir veritabanıyla çalıştırmak için bağlantı bilgileri ortam değişkenleriyle verilir: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`.

## Yol haritası

- [x] **1. Proje iskeleti** — Spring Boot, ana sayfa, fiyat anomali kuralı, altı aşamalı pipeline iskeleti
- [x] **2. İş kuralları ve birim testleri** — yetki belgesi doğrulama, veri tutarlılığı, kapsam raporu, pipeline özetinde test sonuçları
- [x] **3. Alan modeli ve veritabanı** — ilan varlığı ve durumları, referans fiyatlar, PostgreSQL, değerlendirme servisi
- [x] **4. Arayüz ve REST API** — ilan listesi, ilan ekleme formu, admin onay ekranı
- [x] **5. Entegrasyon testleri** — Testcontainers ile gerçek PostgreSQL, API uçları
- [ ] **6. Selenium E2E senaryoları** — ilan oluşturma, anomali uyarısı, admin onayı
- [ ] **7. Docker ve deploy** — imaj oluşturma, bulut ortamına dağıtım, deploy sonrası doğrulama
- [ ] **8. AI test ajanı I** — gereksinim analizi, test senaryosu üretimi, eksik test analizi
- [ ] **9. AI test ajanı II** — senaryoları çalıştırma, hata tespiti, log analizi, rapor
- [ ] **10. Kapanış** — hata durumunda pipeline'ın durduğunun gösterimi, dokümantasyon

## Teknolojiler

Java 21 · Spring Boot 4 · Thymeleaf · PostgreSQL · Flyway · Maven · JUnit · Mockito · JaCoCo · Testcontainers · Selenium · GitHub Actions
