# İlanGuard – Yapay Zekâ Test Ajanı

Bu doküman pipeline'ın beşinci aşamasını anlatır: dil modeli (LLM) kullanan test ajanının ne yaptığını, modelin çıktısına neden körü körüne güvenilmediğini ve aşamanın hangi durumda başarısız olduğunu.

## 1. Ajan ne yapar

| # | Görev | Nasıl |
|---|---|---|
| 1 | Fonksiyonel gereksinimleri analiz edip test senaryoları üretir | Model her kural için test koşullarını çıkarır ve çalıştırılabilir senaryolara dönüştürür |
| 2 | Senaryoları uygulama üzerinde çalıştırır | Her adım, gerçek veritabanıyla çalışan uygulamaya gerçek bir HTTP isteği olarak gönderilir |
| 3 | Beklenmeyen davranışları tespit eder | Yanıt beklentiyle karşılaştırılır; ayrıca `5xx` yanıtları ve uygulama logundaki hatalar aranır |
| 4 | Hata durumunda logları inceleyip olası nedeni değerlendirir | Model isteği, yanıtı ve senaryo sırasındaki logları okuyup nedeni ve kaynağını bildirir |
| 5 | Mevcut testlerde eksik kalan test durumlarını belirler | Model her test koşulu için onu sınayan testi gösterir ya da sınanmadığını bildirir |
| 6 | Sonuçları raporlar | Rapor her koşunun özet sayfasında; her senaryo test raporunda ayrı bir satır |

Ajan uygulamanın parçası değildir: kodu `src/test/java/com/ilanguard/aiagent` altındadır ve uygulamanın jar dosyasına ya da Docker imajına girmez.

## 2. Akış

```mermaid
flowchart TD
    A[docs/gereksinimler.md] --> B[Kural kimlikleri ve geçerli kodlar çıkarılır]
    A --> C[LLM: test koşulları ve senaryolar]
    B --> D{Kod denetimi}
    C --> D
    D -- geçersiz senaryo ya da senaryosuz gereksinim --> C
    D -- geçerli senaryolar --> E[Senaryolar uygulamaya karşı çalıştırılır]
    E --> F{Kod: beklenti karşılandı mı, 5xx ya da logda hata var mı}
    F -- geçti --> R[rapor.md → pipeline özeti]
    F -- geçemedi --> G[LLM: istek, yanıt ve loglardan neden analizi]
    G --> H{Kod: kesin bulgu mu, hüküm kanıtlı mı}
    H --> R

    T[src/test/java] --> I[Test envanteri]
    C -- test koşulları --> J[LLM: her koşulu sınayan testi göster]
    I --> J
    J --> K{Kod denetimi: test depoda var mı}
    K --> R
```

### 2.1. Gereksinim analizi ve senaryo üretimi

1. `RequirementsDocument` gereksinim dokümanını okur ve kimliği olan kuralları (K1.1 … W2), geçerli bulgu kodlarını, ilan durumlarını ve hata kodlarını çıkarır. Bu adımda model kullanılmaz.
2. `ScenarioGenerator` dokümanın tamamını, uygulamanın örnek verilerini ve içinde bulunulan yılı modele verir. Model her gereksinim için önce **test koşullarını** (eşdeğerlik sınıfları, sınır değerleri, kurallar arası bağımlılıklar) yazar, sonra bunları **çalıştırılabilir senaryolara** dönüştürür.
3. Bir senaryo, sırayla gönderilecek HTTP isteklerinden ve her yanıttan beklenenlerden oluşur: durum kodu, ilanın durumu, bulunması ya da bulunmaması gereken bulgu kodları, hata kodu, yanıt gövdesinde geçmesi ya da geçmemesi gereken metin.
4. Dil modelleri karakter saymada güvenilir değildir. Uzunluk sınırı sınayan senaryoda model metni kendisi yazmaz; gövdeye `{repeat:A:120}` yazar, 120 karakterlik metni çalıştırıcı üretir.

### 2.2. Senaryoların çalıştırılması

1. Aşama, uygulamayı gerçek bir web sunucusu ve Docker üzerindeki gerçek bir PostgreSQL ile ayağa kaldırır (entegrasyon testleriyle aynı kurulum).
2. `ScenarioExecutor` her senaryonun adımlarını sırayla gerçek HTTP isteği olarak gönderir. İlan oluşturan adımın döndürdüğü kimlik saklanır ve sonraki adımların adresine konur; böylece "ilan gönder → onayla → yeniden reddetmeyi dene" gibi çok adımlı akışlar çalışır.
3. `StepChecker` her yanıtı adımın beklentileriyle karşılaştırır. Bir senaryonun geçip geçmediğine **dil modeli değil bu kod** karar verir.
4. `LogCapture` uygulamanın loglarını senaryo bazında toplar: her senaryonun kendi çalıştığı sırada yazılan kayıtlar ona aittir.

### 2.3. Beklenmeyen davranışların tespiti

Bir senaryo üç yoldan geçemeyebilir:

| Bulgu | Nasıl saptanır | Niteliği |
|---|---|---|
| Uygulama `5xx` döndü | Her adımda, senaryo istemese de denetlenir (R1) | **Kesin:** beklentiden bağımsız |
| Uygulama logunda hata var | Senaryo sırasında `ERROR` düzeyinde kayıt yazıldıysa | **Kesin:** yanıt beklendiği gibi olsa bile |
| Yanıt beklentiyle uyuşmuyor | Durum kodu, ilan durumu, bulgu, hata kodu ya da gövde farklı | **Değerlendirme gerekir:** beklentiyi de model üretti, yanlış olabilir |

### 2.4. Hata analizi

Geçemeyen senaryolar `FailureAnalyzer` ile tek bir istekte modele gönderilir. Model her biri için gönderilen isteği, beklenen ve gerçekleşen yanıtı ve **senaryo sırasında yazılan uygulama loglarını** (istisnanın sınıfı ve yığın iziyle birlikte) okur; olası nedeni, kanıtını ve bir düzeltme önerisini yazar, başarısızlığın kaynağı için de hüküm verir:

| Hüküm | Anlamı | Aşamaya etkisi |
|---|---|---|
| Uygulama hatası | Uygulamanın davranışı gereksinimlere aykırı | ❌ Aşamayı başarısız kılar |
| Belirsiz | Karar verilemedi | ❌ Aşamayı başarısız kılar (güvenli taraf) |
| Senaryo hatası | Uygulama doğru; modelin ürettiği beklenti yanlış | ✅ Kılmaz; raporda görünür |

### 2.5. Eksik test analizi

1. `TestInventory` depodaki testleri kaynak koddan çıkarır: hangi sınıfta, hangi katmanda (birim, entegrasyon, uçtan uca), hangi adla hangi test var.
2. `GapAnalyzer` ilk adımda çıkarılan test koşullarını numaralandırır (ör. `K3.2-2`: "fiyat tam %65 ise uyarı üretilmez") ve bunları, gereksinim dokümanı ve testlerin kaynak koduyla birlikte modele verir.
3. Model her koşul için ya onu sınayan testi gösterir ya da sınanmadığını gerekçesiyle, önerdiği katman ve öncelikle bildirir.
4. Kapsamı model söylemez, kod hesaplar: bir gereksinimin koşullarının tümü için gerçek bir test gösterildiyse kapsam **tam**, bir kısmı için gösterildiyse **kısmi**, hiçbiri için gösterilmediyse **yok**. Test gösterilemeyen koşullar "mevcut testlerde eksik kalan test durumları" olarak raporlanır.

## 3. Modelin çıktısı nasıl denetlenir

Dil modeli yanılabilir: var olmayan bir bulgu kodu yazabilir, bir gereksinimi atlayabilir, yanlış bir beklenti üretebilir, depoda olmayan bir teste atıf yapabilir. Bu yüzden modelin her çıktısı kodla denetlenir; denetimden geçmeyen çıktı kullanılmaz.

| Denetim | Nerede | Geçemezse |
|---|---|---|
| Senaryonun gereksinim kimliği dokümanda var mı | `ScenarioValidator` | Senaryo reddedilir |
| Bulgu kodları, ilan durumları ve hata kodları dokümanda tanımlı mı | `ScenarioValidator` | Senaryo reddedilir |
| İstek yalnızca izin verilen adreslere mi gidiyor | `ScenarioValidator` | Senaryo reddedilir |
| Senaryo `5xx` yanıtı bekliyor mu (R1'e aykırı) | `ScenarioValidator` | Senaryo reddedilir |
| Beklentiler kendi içinde tutarlı mı; senaryo gerçekten bir şey sınıyor mu | `ScenarioValidator` | Senaryo reddedilir |
| Her gereksinimin en az bir geçerli senaryosu var mı | `ScenarioGenerator` | Eksikler modele yeniden sorulur |
| Senaryo geçti mi | `StepChecker` | Model karar vermez; yalnızca kod |
| `5xx` ya da logda hata varken model "uygulama hatası değil" diyor mu | `FailureAnalyzer` | Modelin hükmü yok sayılır; sonuç uygulama hatasıdır |
| "Senaryo hatası" diyen model, dayandığı cümleyi gereksinim dokümanından aynen gösterebildi mi | `FailureAnalyzer` | Hüküm kabul edilmez; sonuç belirsiz sayılır ve aşama başarısız olur |
| Model her başarısızlığı değerlendirdi mi | `FailureAnalyzer` | Değerlendirilmeyen belirsiz sayılır |
| Model her test koşulunu değerlendirdi mi | `GapAnalyzer` | Atlananlar modele yeniden sorulur |
| Modelin kanıt olarak gösterdiği test depoda gerçekten var mı | `GapAnalyzer` | Atıf ayıklanır, raporda "depoda bulunmayan teste atıf" olarak görünür |
| "Kapsanıyor" denen koşul için geriye gerçek bir test kaldı mı | `GapAnalyzer` | Koşul kapsanmamış sayılır ve raporda not edilir |
| Adında gereksinim kimliği geçen testler var mı | `GapAnalyzer` (modelden bağımsız) | Hiçbir koşulu kapsanmamış görünen gereksinimde çelişki raporda görünür |

Reddedilen senaryolar çöpe atılmaz: reddedilme nedenleriyle birlikte modele geri gönderilir ve yalnızca onların düzeltilmesi istenir (en çok iki tur). Buna rağmen düzelmeyen senaryo atılır ve raporda nedeniyle birlikte listelenir.

### Denetimin sınırları

- **Beklentiyi de model üretir.** Bir senaryonun beklentisi yanlışsa senaryo haksız yere geçemez. Bunu ayırt etmek için modelin ikinci bir değerlendirmesine başvurulur; model bir uyuşmazlığı "senaryo hatası" sayarak aşamanın geçmesini sağlayabilir. Bu hüküm dokümandan birebir alıntı ister ve raporda açıkça görünür, ama yine de bir model görüşüdür. Kesin bulgular (`5xx`, logda hata) bu yolla mazur gösterilemez.
- **Eksik test bulguları kanıtlanamaz.** Kod, modelin gösterdiği testin var olduğunu doğrular; o testin koşulu gerçekten sınadığını ya da "sınanmıyor" denen koşulun gerçekten sınanmadığını kanıtlayamaz. Bu yüzden eksik test bulguları pipeline'ı durdurmaz.
- **Ajan diğer test aşamalarının yerini tutmaz.** Birim, entegrasyon ve uçtan uca testler her koşuda aynı şeyi sınar; ajanın senaryoları koşudan koşuya değişir. Ajan onlara ek bir katmandır.

## 4. Aşama ne zaman başarısız olur

| Durum | Sonuç |
|---|---|
| Dil modeline ulaşılamıyor (yeniden denemeler ve yedek modeller de yanıt vermiyor) | ❌ Aşama başarısız, deploy yapılmaz |
| `GEMINI_API_KEY` tanımlı değil | ❌ Aşama başarısız |
| Düzeltme turlarından sonra bile bir gereksinim için geçerli senaryo yok | ❌ Aşama başarısız |
| Bir senaryoda uygulama `5xx` döndü ya da logunda hata var | ❌ Aşama başarısız |
| Bir senaryo beklentiyi karşılamadı; model uygulama hatası dedi ya da karar veremedi | ❌ Aşama başarısız |
| Bir senaryo beklentiyi karşılamadı; model, dokümandan alıntıyla, beklentinin yanlış olduğunu gösterdi | ✅ Aşama geçer; senaryo raporda "senaryo hatası" |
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
- **Çağrı sayısı:** olağan bir koşuda iki çağrı (senaryo üretimi, eksik test analizi); düzeltme turu gerekirse ya da geçemeyen senaryo varsa birer çağrı daha.

## 6. Çıktılar

Aşama her koşuda `target/ai-agent` klasörünü üretir; pipeline bunu `ai-agent-raporu` adıyla artifact olarak yükler ve `rapor.md` dosyasını koşunun özet sayfasına ekler. Ayrıca her senaryo, "AI Agent Test Raporu" test raporunda ayrı bir test olarak görünür: geçen senaryo başarılı, uygulama hatası ya da belirsiz sonuç başarısız, senaryo hatası "atlandı" olarak.

| Dosya | İçerik |
|---|---|
| `rapor.md` | Özet; gereksinim başına test koşulları ve senaryolar; çalıştırma sonuçları ve geçemeyen senaryoların ayrıntısı (beklenen, gerçekleşen, olası neden, loglar); kapsam tablosu ve eksik test durumları; kodun modelin yanıtında bulduğu sorunlar; model çağrıları |
| `senaryolar.json` | Üretilen senaryoların tamamı |
| `calistirma-sonuclari.json` | Her adımın isteği, yanıtı, denetimleri; senaryo sırasındaki loglar; modelin değerlendirmeleri |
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
| `BodyTemplateTest` | Yineleme kalıbının açılması, hatalı kalıbın reddi |
| `StepCheckerTest` | Her beklenti türünün yanıtla karşılaştırılması; `5xx` yanıtının her zaman başarısızlık sayılması |
| `ScenarioExecutorTest` | Uygulamayı taklit eden yerel bir sunucuya karşı: çok adımlı akış, kimliğin saklanması, ilk başarısız adımda durma, logların senaryoya ayrılması |
| `LogCaptureTest` | Log kayıtlarının ve yığın izlerinin toplanması, kısaltılması |
| `FailureAnalyzerTest` | Sahte modelle: kesin bulgunun mazur gösterilememesi, kanıtsız "senaryo hatası" hükmünün reddi, modele ulaşılamadığında güvenli tarafta kalınması |
| `GapAnalyzerTest` | Sahte modelle: kapsamın kodla hesaplanması, depoda olmayan teste atfın ayıklanması, kanıtsız "kapsanıyor" iddiasının reddi, atlanan koşulun yeniden sorulması |
| `AgentReportTest` | Raporun içeriği; modelden gelen metnin raporu bozamaması |

## 8. Ajanın bugüne kadar ortaya çıkardıkları

Ajanın uygulamada ve testlerde bulduğu gerçek sorunlar:

| Tarih | Bulgu | Nasıl ortaya çıktı | Sonuç |
|---|---|---|---|
| 31 Aralık 2026 | Kilometre = 0 sınır değeri hiçbir testte doğrudan sınanmıyordu. | Eksik test analizi | `ConsistencyCheckerTest#zeroMileageIsNotNegative` eklendi. |
| 1 Ocak 2027 | Gereksinim dokümanı, metin olarak gönderilen sayının (`"2022"`) kabul edildiğini ve tür hatalarının hangi hata koduyla yanıtlandığını açıkça söylemiyordu. | Eksik test analizi: "kesirli değer `VALIDATION_FAILED` döner" koşulu için test gösterilemedi, çünkü uygulama `MALFORMED_REQUEST` dönüyordu. | Doküman netleştirildi; davranışı sabitleyen beş entegrasyon testi eklendi. |
| 2 Ocak 2027 | "İçinde bulunulan yıl" koda sabit yazılırsa birim, entegrasyon ve E2E testlerinin hiçbiri bunu yakalamıyordu. | Gösterim dalında senaryo çalıştırma ([koşu](https://github.com/ibrahimhalilakgl/ilanguard/actions/runs/53323029359)): üç senaryo uygulama hatası buldu. | `ListingEvaluatorTest#yearDependentRulesMoveWithTheClock` eklendi. |

Kodun, modelin kendi çıktısında yakaladığı hatalardan örnekler:

| Modelin hatası | Nasıl yakalandı |
|---|---|
| Depoda bulunmayan iki teste atıf yaptı (`ReferenceDataIT#referencePriceLookupIgnoresWhitespace`, `ListingApiControllerTest#titleIsEscaped`). | Atıflar test envanterine karşı denetlendi ve ayıklandı. |
| 25 gereksinimin hepsine "tam kapsanıyor" dedi, hiç eksik göstermedi. | Analiz koşul bazına indirildi: model her koşul için gerçek bir test göstermek zorunda, kapsamı kod hesaplıyor. |
| "Tam 120 karakterlik başlık" senaryosunda 121 karakter yazdı; uygulama doğru olarak reddetti. | Hata analizi, dokümandan alıntıyla senaryo hatası saydı; sonrasında yineleme kalıbı eklendi. |
| Web sayfasında kesme işaretinin kaçışlı yazımını yanlış varsaydı. | Hata analizi, dokümandan alıntıyla senaryo hatası saydı; üretim yönergesi düzeltildi. |
| Bulgu listesine boş bir kod yazdı. | Doğrulayıcı senaryoyu reddetti, model düzeltti; sonrasında boş öğeler yok sayılır oldu. |

## 9. Yerelde çalıştırma

Uygulama gerçek bir PostgreSQL ile başlatıldığı için Docker gerekir.

```bash
export GEMINI_API_KEY=...                           # Google AI Studio'dan alınan anahtar
mvn verify -DskipUnitTests=true -Pai-agent          # ajanı çalıştırır; rapor: target/ai-agent/rapor.md
```
