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

## 6. Girdi doğrulama

Aşağıdaki koşullar **biçimseldir**: sağlanmazsa ilan hiç kaydedilmez ve gönderen hata alır.

| Kimlik | Kural |
|---|---|
| G1 | Başlık, marka, model, yetki belgesi kodu, model yılı, kilometre ve fiyat zorunludur; metin alanları yalnızca boşluktan oluşamaz. |
| G2 | Başlık en çok 120, marka ve model en çok 60, yetki belgesi kodu en çok 40 karakter olabilir. |
| G3 | Model yılı ve kilometre tam sayı olmalıdır; kesirli değer (ör. `2022.5`) yuvarlanmaz, reddedilir. |
| G4 | Fiyat sayı olmalıdır; tam kısmı en çok 12, ondalık kısmı en çok 2 hane olabilir. |
| G5 | Metin alanları kontrol karakteri içeremez. |

Negatif fiyat, aralık dışı model yılı ya da biçimi bozuk yetki belgesi kodu biçimsel hata **değildir**: ilan kaydedilir ve K1–K2 kurallarına göre reddedilir.

Değerler alanın türüne çevrilerek okunur: sayı olarak okunabilen metin (ör. `"2022"`, `"1060000"`) sayı kabul edilir. Sayıya çevrilemeyen değer (ör. `"ucuz"`, `true`) ve tam sayı alanındaki kesirli değer biçimsel hatadır.

## 7. REST API

İstek ve yanıt gövdeleri JSON'dır.

| Yöntem | Yol | Açıklama | Başarılı yanıt |
|---|---|---|---|
| `POST` | `/api/listings` | İlan gönderir. Reddedilen ilan da kaydedildiği için sonuç gövdedeki `status` alanından okunur. | `201` + ilan, `Location` başlığı |
| `GET` | `/api/listings` | İlanları yeniden eskiye listeler; `?status=APPROVED\|FLAGGED\|REJECTED` ile süzülür. | `200` + ilan listesi |
| `GET` | `/api/listings/{id}` | Tek bir ilanı döner. | `200` + ilan |
| `POST` | `/api/listings/{id}/approve` | Şüpheli ilanı onaylar (A1). | `200` + ilan |
| `POST` | `/api/listings/{id}/reject` | Şüpheli ilanı reddeder (A1). | `200` + ilan |
| `GET` | `/api/reference-prices` | Referans fiyatları listeler. | `200` |

İlan gönderme gövdesi:

```json
{
  "title": "2022 Renault Clio",
  "licenseCode": "3400123",
  "brand": "Renault",
  "model": "Clio",
  "modelYear": 2022,
  "mileageKm": 60000,
  "price": 1060000
}
```

İlan yanıtında bunlara ek olarak `id`, `status`, `findings` (her biri `code`, `severity`, `message`), `createdAt` ve `reviewedAt` bulunur.

Hata yanıtları `{"error": "...", "message": "...", "fields": {...}}` biçimindedir:

| Durum kodu | `error` | Ne zaman |
|---|---|---|
| `400` | `VALIDATION_FAILED` | Türü doğru ama kurala uymayan değer: G1, G2, G4'teki hane sınırı ve G5 ihlali. `fields` içinde alan adına göre mesajlar bulunur. |
| `400` | `MALFORMED_REQUEST` | Gövde geçerli JSON değil ya da bir değer alanın türüne çevrilemiyor: sayıya çevrilemeyen değer (G4), tam sayı alanında kesirli değer (G3). |
| `400` | `INVALID_PARAMETER` | Yol ya da sorgu parametresi geçersiz (ör. sayı olmayan kimlik, bilinmeyen `status`). |
| `404` | `LISTING_NOT_FOUND` | İstenen ilan yok. |
| `409` | `LISTING_NOT_REVIEWABLE` | Onay beklemeyen ilan için karar verilmeye çalışıldı (A2). |

| Kimlik | Kural |
|---|---|
| R1 | Hiçbir girdi `5xx` yanıtına yol açmamalıdır; beklenmeyen bir `5xx` yazılım hatasıdır. |

## 8. Web arayüzü

| Yol | Ekran |
|---|---|
| `/listings` | Yayındaki (onaylanmış) ilanlar |
| `/listings/new` | İlan formu. Biçimsel hata varsa form, alan bazında hata mesajlarıyla yeniden gösterilir. |
| `/listings/{id}` | İlan ayrıntısı: durum ve bulgular. Form gönderildikten sonra bu sayfaya yönlendirilir. |
| `/admin` | Onay bekleyen ilanlar (onayla / reddet) ve tüm ilanların listesi |

| Kimlik | Kural |
|---|---|
| W1 | Kullanıcının girdiği metinler sayfalarda düz metin olarak gösterilir; HTML ya da betik olarak yorumlanmaz. |
| W2 | Olmayan bir ilanın sayfası `404` döner. |

Admin ekranı için kimlik doğrulama bu projenin kapsamı dışındadır.

## 9. Örnek veriler

Yetki belgesi kayıtları ve referans fiyatlar uygulamayla birlikte gelen örnek verilerdir; resmî bir sisteme bağlantı yoktur.
