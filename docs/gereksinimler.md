# İlanGuard – Fonksiyonel Gereksinimler

Bu doküman uygulamanın davranışını tanımlar. Testler bu dokümandaki kurallara göre yazılır; her kuralın bir kimliği vardır.

## 1. Kapsam

İlanGuard, araç ilanlarını gönderildikleri anda üç iş kuralına göre değerlendirir ve her ilana bir durum atar. Şüpheli bulunan ilanlar admin kararına bırakılır.

## 2. İlan alanları

| Alan | Tür | Açıklama |
|---|---|---|
| Başlık | metin | İlanın başlığı |
| Marka, model | metin | Referans fiyatı bulmak için kullanılır |
| Model yılı | tam sayı | Aracın model yılı |
| Kilometre | tam sayı | Aracın kilometresi |
| Fiyat | ondalık sayı (TL) | İstenen satış fiyatı |
| Yetki belgesi kodu | metin | İlan sahibinin yetki belgesi kodu |

## 3. İş kuralları

Her kural bir veya daha fazla **bulgu** üretebilir. Bulguların iki önem düzeyi vardır: **HATA** ve **UYARI**.

### K1 – Yetki belgesi kontrolü

| Kimlik | Kural | Bulgu | Düzey |
|---|---|---|---|
| K1.1 | Kod, baştaki ve sondaki boşluklar atıldıktan sonra tam 7 rakamdan oluşmalı ve ilk iki hanesi 01–81 arasında bir il kodu olmalıdır. | `LICENSE_INVALID_FORMAT` | HATA |
| K1.2 | Biçimi geçerli kod, yetki belgesi kayıtlarında bulunmalıdır. | `LICENSE_NOT_FOUND` | HATA |
| K1.3 | Kayıtlı yetki belgesinin durumu aktif olmalıdır; askıya alınmış veya iptal edilmiş belgeler kabul edilmez. | `LICENSE_NOT_ACTIVE` | HATA |

Biçimi geçersiz kod için kayıtlara bakılmaz.

### K2 – Veri tutarlılığı

Araç yaşı = içinde bulunulan yıl − model yılı (negatif çıkarsa 0 kabul edilir).

| Kimlik | Kural | Bulgu | Düzey |
|---|---|---|---|
| K2.1 | Fiyat sıfırdan büyük olmalıdır. | `PRICE_NOT_POSITIVE` | HATA |
| K2.2 | Model yılı 1950'den küçük, içinde bulunulan yılın bir fazlasından büyük olamaz. | `MODEL_YEAR_OUT_OF_RANGE` | HATA |
| K2.3 | Kilometre negatif olamaz. | `MILEAGE_NEGATIVE` | HATA |
| K2.4 | Kilometre, (araç yaşı + 1) × 50.000 km'yi aşarsa olağandışı yüksek sayılır. | `MILEAGE_TOO_HIGH_FOR_AGE` | UYARI |
| K2.5 | Araç yaşı 5 veya daha fazlaysa ve kilometre, araç yaşı × 1.000 km'nin altındaysa olağandışı düşük sayılır. | `MILEAGE_TOO_LOW_FOR_AGE` | UYARI |

K2.4 ve K2.5 yalnızca model yılı (K2.2) ve kilometre (K2.3) geçerliyse uygulanır.

### K3 – Fiyat anomali tespiti

| Kimlik | Kural | Bulgu | Düzey |
|---|---|---|---|
| K3.1 | Aracın referans piyasa fiyatı marka, model ve model yılına göre bulunur; marka ve modelde büyük/küçük harf ayrımı yapılmaz. Referans yoksa ilan incelemeye düşer. | `NO_REFERENCE_PRICE` | UYARI |
| K3.2 | Fiyat, referans fiyatın %65'inden düşükse şüpheli derecede düşüktür. | `PRICE_SUSPICIOUSLY_LOW` | UYARI |
| K3.3 | Fiyat, referans fiyatın %135'inden yüksekse şüpheli derecede yüksektir. | `PRICE_SUSPICIOUSLY_HIGH` | UYARI |

Tam sınır değerleri (referansın %65'i ve %135'i) normal kabul edilir. K3 yalnızca fiyat (K2.1) ve model yılı (K2.2) geçerliyse uygulanır.

## 4. İlan durumu

Bir ilanda üç kuralın tümü çalıştırılır ve bulguların hepsi kaydedilir. Durum bulgulardan türetilir:

| Kimlik | Koşul | Durum |
|---|---|---|
| D1 | En az bir HATA düzeyinde bulgu var | `REJECTED` (reddedildi) |
| D2 | HATA yok, en az bir UYARI var | `FLAGGED` (şüpheli, admin kararı bekliyor) |
| D3 | Hiç bulgu yok | `APPROVED` (onaylandı) |

## 5. Admin kararı

| Kimlik | Kural |
|---|---|
| A1 | Admin, `FLAGGED` durumundaki bir ilanı onaylayabilir (`APPROVED`) ya da reddedebilir (`REJECTED`). |
| A2 | `APPROVED` ve `REJECTED` durumundaki ilanların durumu değiştirilemez. |
| A3 | Admin kararı ilanın bulgularını silmez; karar zamanı kaydedilir. |

## 6. Örnek veriler

Yetki belgesi kayıtları ve referans fiyatlar uygulamayla birlikte gelen örnek verilerdir; resmî bir sisteme bağlantı yoktur.
