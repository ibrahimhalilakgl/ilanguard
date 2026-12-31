# İlanGuard – Yapay Zekâ Test Ajanı

Bu doküman pipeline'ın beşinci aşamasını anlatır: dil modeli (LLM) kullanan test ajanının ne yaptığını, modelin çıktısına neden körü körüne güvenilmediğini ve aşamanın hangi durumda başarısız olduğunu.

## 1. Ajan ne yapar

| # | Görev | Durum |
|---|---|---|
| 1 | Fonksiyonel gereksinimleri analiz edip test senaryoları üretir | ✅ |
| 2 | Mevcut testlerde eksik kalan test durumlarını belirler | ✅ |
| 3 | Senaryoları uygulama üzerinde çalıştırır | ⏳ 9. parça |
| 4 | Beklenmeyen davranışları tespit eder | ⏳ 9. parça |
| 5 | Hata durumunda logları inceleyip olası nedeni değerlendirir | ⏳ 9. parça |
| 6 | Sonuçları raporlar | ✅ (çalıştırma sonuçları 9. parçada eklenecek) |

Ajan uygulamanın parçası değildir: kodu `src/test/java/com/ilanguard/aiagent` altındadır ve uygulamanın jar dosyasına ya da Docker imajına girmez.

## 2. Akış

```mermaid
flowchart TD
    A[docs/gereksinimler.md] --> B[Kural kimlikleri ve geçerli kodlar çıkarılır]
    A --> C[LLM: test koşulları ve senaryolar]
    B --> D{Kod denetimi}
    C --> D
    D -- geçersiz senaryo ya da senaryosuz gereksinim --> E[Sorunlar modele geri bildirilir]
    E --> C
    D -- geçerli --> F[senaryolar.json]

    G[src/test/java] --> H[Test envanteri]
    C -- test koşulları --> I[LLM: her koşulu sınayan testi göster]
    H --> I
    I --> J{Kod denetimi: test depoda var mı}
    H --> J
    J -- atlanan koşul --> I
    J --> K[eksik-test-analizi.json]

    F --> L[rapor.md → pipeline özeti]
    K --> L
```

### 2.1. Gereksinim analizi ve senaryo üretimi

1. `RequirementsDocument` gereksinim dokümanını okur ve kimliği olan kuralları (K1.1 … W2), geçerli bulgu kodlarını, ilan durumlarını ve hata kodlarını çıkarır. Bu adımda model kullanılmaz.
2. `ScenarioGenerator` dokümanın tamamını, uygulamanın örnek verilerini ve içinde bulunulan yılı modele verir. Model her gereksinim için önce **test koşullarını** (eşdeğerlik sınıfları, sınır değerleri, kurallar arası bağımlılıklar) yazar, sonra bunları **çalıştırılabilir senaryolara** dönüştürür.
3. Bir senaryo, sırayla gönderilecek HTTP isteklerinden ve her yanıttan beklenenlerden oluşur: durum kodu, ilanın durumu, bulunması ya da bulunmaması gereken bulgu kodları, hata kodu, yanıt gövdesinde geçmesi ya da geçmemesi gereken metin.

### 2.2. Eksik test analizi

1. `TestInventory` depodaki testleri kaynak koddan çıkarır: hangi sınıfta, hangi katmanda (birim, entegrasyon, uçtan uca), hangi adla hangi test var.
2. `GapAnalyzer` ilk adımda çıkarılan test koşullarını numaralandırır (ör. `K3.2-2`: "fiyat tam %65 ise uyarı üretilmez") ve bunları, gereksinim dokümanı ve testlerin kaynak koduyla birlikte modele verir.
3. Model her koşul için ya onu sınayan testi gösterir ya da sınanmadığını gerekçesiyle, önerdiği katman ve öncelikle bildirir.
4. Kapsamı model söylemez, kod hesaplar: bir gereksinimin koşullarının tümü için gerçek bir test gösterildiyse kapsam **tam**, bir kısmı için gösterildiyse **kısmi**, hiçbiri için gösterilmediyse **yok**. Test gösterilemeyen koşullar "mevcut testlerde eksik kalan test durumları" olarak raporlanır.

## 3. Modelin çıktısı nasıl denetlenir

Dil modeli yanılabilir: var olmayan bir bulgu kodu yazabilir, bir gereksinimi atlayabilir, depoda olmayan bir teste atıf yapabilir. Bu yüzden modelin her çıktısı kodla denetlenir; denetimden geçmeyen çıktı kullanılmaz.

| Denetim | Nerede | Geçemezse |
|---|---|---|
| Senaryonun gereksinim kimliği dokümanda var mı | `ScenarioValidator` | Senaryo reddedilir |
| Bulgu kodları, ilan durumları ve hata kodları dokümanda tanımlı mı | `ScenarioValidator` | Senaryo reddedilir |
| İstek yalnızca izin verilen adreslere mi gidiyor | `ScenarioValidator` | Senaryo reddedilir |
| Senaryo `5xx` yanıtı bekliyor mu (R1'e aykırı) | `ScenarioValidator` | Senaryo reddedilir |
| Beklentiler kendi içinde tutarlı mı; senaryo gerçekten bir şey sınıyor mu | `ScenarioValidator` | Senaryo reddedilir |
| Her gereksinimin en az bir geçerli senaryosu var mı | `ScenarioGenerator` | Eksikler modele yeniden sorulur |
| Model her test koşulunu değerlendirdi mi | `GapAnalyzer` | Atlananlar modele yeniden sorulur |
| Modelin kanıt olarak gösterdiği test depoda gerçekten var mı | `GapAnalyzer` | Atıf ayıklanır, raporda "depoda bulunmayan teste atıf" olarak görünür |
| "Kapsanıyor" denen koşul için geriye gerçek bir test kaldı mı | `GapAnalyzer` | Koşul kapsanmamış sayılır ve raporda not edilir |
| Adında gereksinim kimliği geçen testler var mı | `GapAnalyzer` (modelden bağımsız) | Hiçbir koşulu kapsanmamış görünen gereksinimde çelişki raporda görünür |

Reddedilen senaryolar çöpe atılmaz: reddedilme nedenleriyle birlikte modele geri gönderilir ve yalnızca onların düzeltilmesi istenir (en çok iki tur). Buna rağmen düzelmeyen senaryo atılır ve raporda nedeniyle birlikte listelenir.

Denetimin sınırı da bellidir. Kod, modelin gösterdiği testin **var olduğunu** doğrular; o testin koşulu gerçekten sınadığını ya da "sınanmıyor" denen bir koşulun gerçekten sınanmadığını kanıtlayamaz. Bu yüzden eksik test bulguları pipeline'ı durdurmaz; her biri modelin gerekçesiyle birlikte geliştiricinin değerlendirmesine sunulur.

## 4. Aşama ne zaman başarısız olur

| Durum | Sonuç |
|---|---|
| Dil modeline ulaşılamıyor (yeniden denemeler ve yedek modeller de yanıt vermiyor) | ❌ Aşama başarısız, deploy yapılmaz |
| `GEMINI_API_KEY` tanımlı değil | ❌ Aşama başarısız |
| Düzeltme turlarından sonra bile bir gereksinim için geçerli senaryo yok | ❌ Aşama başarısız |
| Eksik test analizi bir test koşulunu değerlendirmeden bıraktı | ❌ Aşama başarısız |
| Mevcut testlerde eksik kalan test durumu bulundu | ✅ Aşama geçer; bulgular raporda |
| Bazı senaryolar denetimden geçemedi ama her gereksinimin geçerli senaryosu var | ✅ Aşama geçer; atılanlar raporda |

Ajan çalışamadığında aşamanın sessizce geçmesi yerine başarısız olması bilinçli bir tercihtir: yapay zekâ testinden geçmemiş bir sürüm, geçmiş gibi canlıya çıkmaz.

## 5. Dil modeli

- **Servis:** Google Gemini API (ücretsiz katman). Anahtar GitHub'da `GEMINI_API_KEY` adlı gizli anahtardır; koda, kayıtlara ya da rapora yazılmaz.
- **Modeller:** sırasıyla `gemini-3.8-flash`, `gemini-3.5-flash`, `gemini-3.1-flash-lite`. Liste `GEMINI_MODELS` ortam değişkeniyle değiştirilebilir.
- **Dayanıklılık:** geçici hatalarda (429, 5xx, bağlantı hatası) aynı model artan beklemeyle yeniden denenir; model yanıt veremiyorsa (kota doldu, model kaldırıldı, zaman aşımı) sıradaki modele geçilir.
- **Yapılandırılmış çıktı:** modelden serbest metin değil, şeması verilmiş JSON istenir. Ajan yanıtı metin olarak yorumlamaz, alan alan okur.
- **İstemci:** `GeminiClient`, JDK'nın HTTP istemcisiyle yazılmıştır; ek kütüphane gerektirmez. Ajanın geri kalanı modeli `LlmClient` arayüzü üzerinden görür, bu sayede birim testleri gerçek model yerine sahte bir istemciyle çalışır.

## 6. Çıktılar

Aşama her koşuda `target/ai-agent` klasörünü üretir; pipeline bunu `ai-agent-raporu` adıyla artifact olarak yükler ve `rapor.md` dosyasını koşunun özet sayfasına ekler.

| Dosya | İçerik |
|---|---|
| `rapor.md` | Özet, gereksinim başına test koşulları ve senaryolar, kapsam tablosu, mevcut testlerde eksik kalan test durumları, kodun modelin yanıtında bulduğu sorunlar, model çağrıları |
| `senaryolar.json` | Üretilen senaryoların tamamı (9. parçada bu dosyadaki senaryolar uygulamaya karşı çalıştırılacak) |
| `eksik-test-analizi.json` | Koşul başına durum: sınayan testler ya da sınanmama gerekçesi, önerilen katman ve öncelik |
| `model-kayitlari/` | Modele gönderilen her istek ve alınan her yanıt |

## 7. Ajanın kendi testleri

Ajanın kodu da test edilir; bu testler gerçek modeli çağırmaz ve Unit Test aşamasında çalışır.

| Test | Ne doğrulanır |
|---|---|
| `GeminiClientTest` | Yerel sahte bir HTTP sunucusuna karşı: yeniden deneme, yedek modele geçiş, kota beklemesi, yarım yanıtın reddi, anahtarın sızmaması |
| `RequirementsDocumentTest` | Gerçek gereksinim dokümanından 25 kuralın ve geçerli kodların çıkarılması |
| `TestInventoryTest` | Testlerin kaynak koddan çıkarılması, katmanların belirlenmesi |
| `ScenarioValidatorTest` | Geçersiz senaryoların her türünün yakalanması |
| `ScenarioGeneratorTest` | Sahte modelle: düzeltme turları, senaryosuz gereksinim, bozuk yanıt, yinelenen senaryo |
| `GapAnalyzerTest` | Sahte modelle: kapsamın kodla hesaplanması, depoda olmayan teste atfın ayıklanması, kanıtsız "kapsanıyor" iddiasının reddi, atlanan koşulun yeniden sorulması |
| `AgentReportTest` | Raporun içeriği; modelden gelen metnin raporu bozamaması |

## 8. Yerelde çalıştırma

```bash
export GEMINI_API_KEY=...                           # Google AI Studio'dan alınan anahtar
mvn verify -DskipUnitTests=true -Pai-agent          # ajanı çalıştırır; rapor: target/ai-agent/rapor.md
```
