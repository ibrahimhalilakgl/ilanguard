-- Örnek yetki belgesi kayıtları. Gerçek kişi ya da kurumlarla ilgisi yoktur.
INSERT INTO license_record (code, holder_name, status) VALUES
    ('3400123', 'Boğaziçi Otomotiv',    'ACTIVE'),
    ('0600456', 'Başkent Oto Galeri',   'ACTIVE'),
    ('3500789', 'Ege Motorlu Araçlar',  'ACTIVE'),
    ('0100321', 'Çukurova Oto',         'SUSPENDED'),
    ('6100654', 'Karadeniz Otomotiv',   'CANCELLED');

-- Örnek referans piyasa fiyatları (TL)
INSERT INTO reference_price (brand, model, model_year, average_price) VALUES
    ('Renault',    'Clio',    2020,  900000),
    ('Renault',    'Clio',    2021,  980000),
    ('Renault',    'Clio',    2022, 1060000),
    ('Renault',    'Clio',    2023, 1150000),
    ('Renault',    'Clio',    2024, 1250000),
    ('Renault',    'Clio',    2025, 1360000),

    ('Fiat',       'Egea',    2020,  800000),
    ('Fiat',       'Egea',    2021,  870000),
    ('Fiat',       'Egea',    2022,  940000),
    ('Fiat',       'Egea',    2023, 1020000),
    ('Fiat',       'Egea',    2024, 1110000),
    ('Fiat',       'Egea',    2025, 1200000),

    ('Toyota',     'Corolla', 2020, 1150000),
    ('Toyota',     'Corolla', 2021, 1250000),
    ('Toyota',     'Corolla', 2022, 1350000),
    ('Toyota',     'Corolla', 2023, 1470000),
    ('Toyota',     'Corolla', 2024, 1600000),
    ('Toyota',     'Corolla', 2025, 1740000),

    ('Volkswagen', 'Passat',  2020, 1700000),
    ('Volkswagen', 'Passat',  2021, 1850000),
    ('Volkswagen', 'Passat',  2022, 2000000),
    ('Volkswagen', 'Passat',  2023, 2200000),
    ('Volkswagen', 'Passat',  2024, 2400000),
    ('Volkswagen', 'Passat',  2025, 2600000);
