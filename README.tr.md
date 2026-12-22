# Transaction Stream Monitor

[English](README.md) | **Türkçe**

Kart ödemelerini canlı izler, şüpheli olanları bir saniyeden kısa sürede işaretler ve her gece bu uyarıların ne
kadar isabetli olduğunu ölçer. Bir ödeme sistemindeki fraud tespit mimarisinin simülasyonudur; bütün veriler
sentetiktir.

**Java 21, Spring Boot 4, Kafka Streams, PostgreSQL, Airflow, React, Docker**

![Panel](docs/dashboard.jpg)

```mermaid
flowchart LR
    T[transaction-service] -->|transactions| K[(Kafka)]
    K --> S[fraud-service<br/>kurallar + kart durumu]
    S -->|transactions.evaluated| K2[(Kafka)] --> W[fraud-service<br/>yazıcı] --> P[(PostgreSQL)]
    S -->|bozuk mesajlar| D[(transactions.dead-letter)]
    T -->|cevap anahtarı| P
    A[Airflow, her gece] <--> P
    P --> R[React paneli]
```

## Çalıştırma

Yalnızca Docker gerekir.

```sh
docker compose up -d --build                    # panel: http://localhost:3000
docker compose --profile batch up -d            # Airflow'u ekler (yaklaşık 2 GB bellek): http://localhost:8080
```

Simülatör önce bir günlük geçmiş üretir, sonra saniyede 5 ödeme gönderir ve yaklaşık 20 saniyede bir fraud
senaryosu başlatır. `docker compose --profile batch down` her şeyi durdurur; sonuna `-v` eklenirse veriler de silinir.

## Kurallar

| Kural | Ne zaman uyarır? | Bilinen zayıflığı |
|---|---|---|
| `VELOCITY` | Bir karttan bir dakika içinde 5 ödeme geçerse | Sabırlı bir hırsız 5'in altında kalır |
| `IMPOSSIBLE_TRAVEL` | Mağazada yapılan iki ödeme 900 km/sa üzerinde hız gerektiriyorsa | Yanlış şehre kayıtlı iş yeri |
| `UNUSUAL_AMOUNT` | Tutar, kartın ortalamasının 5 katını aşarsa (5 ödemeden sonra) | Dürüst müşterinin büyük alışverişi |

Simülatör bu zayıf noktaları bilerek üretir; böylece precision ve recall anlamsız bir %100 olmaz. `fraud-service`
cevap anahtarını göremez, çünkü veritabanı kullanıcısının o şemaya erişimi yoktur.

## Tasarım kararları

**Mesaj anahtarı kart numarasıdır.** Kafka sırayı yalnızca partition içinde korur. Anahtar `cardId` olunca bir kartın
bütün ödemeleri aynı partition'a ve aynı thread'e gider, kuralların kilide ihtiyacı kalmaz.

**Kurallar olay zamanını kullanır.** Geç gelen bir ödeme, gerçekten yapıldığı dakikada sayılır.

**RabbitMQ yerine Kafka.** Olaylar işlendikten sonra da saklanır, bu yüzden yeni veya düzeltilmiş kurallar eski
ödemelerde çalıştırılabilir. Birbirinden bağımsız işleri dağıtmak için RabbitMQ daha basit bir seçim olurdu.

**Kart durumu Kafka Streams'te tutulur.** Her kartın son ödemeleri yerel bir depoda, değişiklik kaydı Kafka'dadır.
Çöken servis sayaçlarını oradan geri yükler. Redis de olurdu, ama işletilecek bir sistem daha demektir ve Kafka'nın
transaction'larına dahil değildir.

**Exactly once ve bittiği yer.** Okuma, durum ve çıktı tek bir Kafka transaction'ıdır (`exactly_once_v2`). PostgreSQL
bunun parçası olmadığı için yazma işlemi idempotent'tir: `transaction_id` birincil anahtardır ve kayıtlar
`ON CONFLICT DO NOTHING` ile eklenir.

**Bozuk mesajlar kuyruğu tıkamaz.** Nedeniyle birlikte `transactions.dead-letter` topic'ine gider.

**Neden Airflow?** Günde tek bir sorgu için `@Scheduled` yeterdi. Airflow yeniden deneme, çalışma geçmişi, tutarlılık
kontrolü ve kural değişince geçmiş günleri yeniden hesaplama imkânı ekler.

**Neden iki servis?** Fraud tespiti yavaşladığında ya da durduğunda ödeme sistemi etkilenmemelidir. Kurallar ile
veritabanına yazan kısım ise aynı serviste kalır: birlikte değişirler, ayırmak yalnızca bir kurulum daha getirirdi.

## Hata senaryoları ve testler

| Ne ters gider? | Ne olur? | Doğrulayan |
|---|---|---|
| Aynı mesaj iki kez gelir | Bir kez sayılır ve kaydedilir | `FraudTopologyTest`, `FraudServiceIT` |
| Yerel kart durumu kaybolur | Kafka'dan geri yüklenir, kural yine çalışır | `FraudServiceIT` |
| Servis yük altında öldürülür | Hiçbir ödeme kaybolmaz | `scripts/crash-test.sh` |
| Mesaj bozuktur | Dead-letter topic'ine gider, işleme devam eder | `FraudTopologyTest`, `FraudServiceIT` |
| Mesaj geç gelir | Doğru dakikada sayılır | `FraudRulesTest` |

```sh
scripts/test.sh transaction-service
scripts/test.sh fraud-service
scripts/test.sh fraud-service test -Dtest=FraudServiceIT     # gerçek Kafka ve PostgreSQL (Testcontainers)
docker compose exec airflow python /opt/airflow/tests/test_daily_report.py
scripts/crash-test.sh
scripts/load-test.sh 1000 30
```

Windows'ta script'leri Git Bash ile çalıştırın. Airflow satırının başına `MSYS_NO_PATHCONV=1` ekleyin.

## Sonuçlar

Kafka dahil her şey aynı dizüstü bilgisayarda çalışırken ölçüldü (Docker Desktop, 12 CPU thread'i, Docker'a ayrılan
12 GB bellek).

| Test | Sonuç |
|---|---|
| 20 saniye boyunca saniyede 1.000 ödeme | 20.000 ödemenin tamamı kaydedildi; Kafka'dan PostgreSQL'e p50 158 ms, p95 420 ms, p99 614 ms |
| Saniyede 500 ödemede `fraud-service` öldürüldü | 10.000 ödemenin tamamı kaydedildi; 31 saniye kayıt yapılmadı, bunun 5 saniyesi bilerek beklendi |
| Bir simülasyon gününde kurallar (20.156 ödeme, 100 fraud senaryosu) | precision %66,2, recall %63,0 |

## Sınırlar

- Tek Kafka broker'ı var ve replikasyon yok: demo için yeterli, canlı ortam için değil.
- Kuralların eşikleri elle seçildi. Precision ve recall gerçek dolandırıcılığı değil, simülatörün senaryolarını anlatır.
- Panelde ve Airflow'da giriş ekranı yok. Bütün portlar `127.0.0.1` adresine bağlı.
- Tekrarlanan mesajlar, kartın son iki saatlik ödemeleri içinde tanınır. Daha eskilerini birincil anahtar durdurur, ama
  ortalamaya bir kez daha katılırlar.
