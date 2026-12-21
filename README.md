# Fabrika Stok Yönetim ve İkaz Sistemi

Java 21 ile yazılmış, bir fabrikanın hammadde, yarı mamul ve mamul stoklarını yöneten bir sistem.
Ürün girişi, stok kontrolü ve **stok azaldığında / bittiğinde otomatik ikaz** sağlar. Bunun yanında
üretim planlama (MRP), satın alma, talep tahmini ve raporlama da yapar.

## Özellikler

### Stok yönetimi
- **Çoklu depo:** Hammadde, üretim ve mamul depoları; depolar arası transfer
- **Parti (lot) takibi:** Her girişin kendi parti numarası, maliyeti ve son kullanma tarihi (SKT) olur
- **FIFO / FEFO:** Normal ürünler "ilk giren ilk çıkar", bozulabilir ürünler "ilk bozulan ilk çıkar" kuralıyla düşülür
- SKT'si geçmiş partiler çıkışa kapanır ve kullanılabilir stoğa sayılmaz
- **Sayım düzeltmesi** (fazla ya da eksik), **fire / hurda** kaydı
- Her hareket değiştirilemez bir kayıt olarak saklanır (denetim izi)
- Bölünemeyen birimlerde (adet, paket) küsuratlı miktar girilemez

### İkaz (uyarı) sistemi
| Durum | Seviye | Ne zaman |
|---|---|---|
| Stok Tükendi | KRİTİK | Kullanılabilir stok 0 olduğunda |
| Kritik Stok | KRİTİK | Stok, emniyet stoğuna ya da altına düştüğünde |
| Düşük Stok | UYARI | Stok, sipariş noktasına ya da altına düştüğünde |
| SKT Yaklaşıyor | UYARI | Partinin SKT'sine ayarlanan gün sayısı (varsayılan 30) kaldığında |
| SKT Geçti | KRİTİK | Partinin son kullanma tarihi geçtiğinde |
| Fazla Stok | BİLGİ | Stok, azami stoğu aştığında |

- Uyarılar her stok hareketinden sonra **anında** değerlendirilir. Kritik uyarılarda konsol sesli ikaz verir.
- Aynı durum için uyarı tekrar tekrar üretilmez. Seviye değişirse (düşük → tükendi) eski uyarı kapanır, yenisi açılır.
- Stok normale dönünce uyarı kendiliğinden **"çözüldü"** olarak kapanır.
- Uyarılar `logs/uyarilar.log` dosyasına da yazılır. Arka planda 5 dakikada bir SKT taraması çalışır.
- Observer deseni kullanıldığı için `AlertListener` arayüzüyle e-posta, SMS veya Slack bildirimi kolayca eklenebilir.

### Üretim (ürün ağacı ve MRP)
- **Çok seviyeli reçete (ürün ağacı):** Mamul → yarı mamul → hammadde; her bileşen için fire oranı tanımlanabilir
- Reçetede **döngü tespiti** yapılır (A → B → A gibi hatalı tanımlar reddedilir)
- **Malzeme ihtiyaç analizi (MRP):** Önce mevcut stok kullanılır. Eksik yarı mamuller kendi reçetelerine göre alt bileşenlere ayrılarak net ihtiyaç bulunur.
- **Üretim emri:** Emir tamamlanırken tüm bileşenler **tek seferde (atomik)** düşülür; biri bile yetmezse hiçbir şey değişmez. Mamulün maliyeti, gerçekte tüketilen partilerin maliyetinden hesaplanır.
- Mevcut stokla en fazla kaç birim üretilebileceği hesaplanır, maliyet tahmini ve "nerede kullanılıyor" analizi yapılır
- Planlanmış üretim emirleri bileşen stoğundan **rezerve** edilir

### Satın alma ve talep tahmini
- Tedarikçi ve satın alma siparişi yönetimi; **kısmi teslim** alma ve geciken sipariş takibi
- **Talep tahmini:** Son N günün tüketimine göre günlük ortalama tüketim ve kaç günlük stok kaldığı hesaplanır
- **Dinamik sipariş noktası** = günlük tüketim × tedarik süresi + emniyet stoğu
- **EOQ** (ekonomik sipariş miktarı) = √(2·D·S / H)
- Stok pozisyonu = kullanılabilir stok + yoldaki siparişler − üretim rezervasyonları
- Tek tuşla, önerilerden **tedarikçi bazında gruplanmış otomatik sipariş** oluşturulabilir

### Raporlar
- Genel stok durumu ve stok değerleme (parti maliyetiyle, depo bazında)
- **ABC analizi** (tüketim değerine göre A / B / C sınıfları)
- SKT raporu, **hareketsiz (ölü) stok** raporu, hareket geçmişi
- Excel uyumlu **CSV dışa aktarım**

## Kurulum ve çalıştırma

Gereksinimler: **Java 21+** ve **Maven 3.8+**

```bash
mvn package
```

```bash
java -jar target/fabrika-stok.jar --demo
```

`--demo` parametresi örnek bir metal mobilya fabrikasının verisini yükler ve son 60 günlük
tüketimi simüle eder. Böylece tahmin, ABC analizi ve uyarılar ilk açılışta dolu gelir.

| Parametre | Açıklama |
|---|---|
| `--data dosya.json` | Veri dosyasının yolu (varsayılan `data/fabrika-stok.json`) |
| `--demo` | Veri dosyası boşsa örnek veri yükler |
| `--no-color` | Renkli konsol çıktısını kapatır |

Veriler JSON dosyasına yazılır. Her işlemden sonra otomatik kaydedilir; yazma işlemi atomik
yapıldığından yarıda kesilen bir kayıt dosyayı bozmaz.

Testleri çalıştırmak için:

```bash
mvn test
```

## Mimari

```
com.fabrika.stok
├── Main                     Giriş noktası, parametreler
├── model/                   Ürün, depo, parti, hareket, reçete, sipariş, uyarı ...
├── service/
│   ├── CatalogService       Ürün / depo / tedarikçi ana verisi ve doğrulama
│   ├── InventoryService     Parti bazlı stok, FIFO/FEFO, transfer, sayım, işlem kilidi
│   ├── AlertService         Seviye ve SKT uyarıları, tekilleştirme, otomatik çözme
│   ├── ProductionService    Reçete, döngü kontrolü, MRP, üretim emirleri
│   ├── PurchaseService      Satın alma siparişleri, kısmi teslim
│   ├── ForecastService      Tüketim tahmini, dinamik sipariş noktası, EOQ, öneriler
│   ├── ReportService        Raporlar ve CSV
│   └── FactoryContext       Servislerin birbirine bağlanması, arka plan izleyici
├── alert/                   AlertListener (Observer): konsol ve dosya bildirimleri
├── persistence/             JSON depolama (Gson), atomik yazma
├── exception/               İş kuralı hataları
├── ui/                      Türkçe menülü konsol arayüzü ve demo verisi
└── util/                    Sayı biçimleme, kimlik üretimi, tablo çizimi, ayarlanabilir saat
```

**Tasarım notları**
- Miktar ve para hesaplarında yuvarlama hatası olmaması için `BigDecimal` kullanılır.
- Bütün yazma işlemleri tek bir `ReentrantReadWriteLock` altında yürür. Çok adımlı işlemler
  (üretim, sipariş teslimi) önce kontrol edilip sonra uygulanır, böylece atomik olur.
- Zaman, servislere `Clock` olarak verilir. Bu sayede testlerde ve demoda zaman ileri ya da geri alınabilir.
- Kimlik sayaçları veriyle birlikte saklandığından yeniden başlatmada kimlikler çakışmaz.
