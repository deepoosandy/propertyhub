-- Reference data: amenities. Idempotent upserts keyed on code.
-- PROVISIONAL starter list (2026-12-04): the product owner will add/adjust later. Add new rows here;
-- never reuse or rename a code once listings use it (codes are stored on listings and in the API).
-- Type groups: residential = APARTMENT, INDEPENDENT_HOUSE, VILLA, BUILDER_FLOOR;
-- commercial = SHOP, OFFICE, WAREHOUSE, SHOWROOM; land = PLOT, AGRICULTURAL_LAND.
-- Type-specific facts (road width, boundary wall, corner plot) belong in properties.attributes, not here.

INSERT INTO amenities (code, label, category, applicable_types) VALUES
-- Utilities
('POWER_BACKUP',          'Power backup',               'UTILITIES', '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","SHOP","OFFICE","WAREHOUSE","SHOWROOM"]'),
('WATER_SUPPLY_24X7',     '24x7 water supply',          'UTILITIES', '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","SHOP","OFFICE","SHOWROOM"]'),
('BOREWELL',              'Borewell',                   'UTILITIES', '["INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","PLOT","AGRICULTURAL_LAND"]'),
('RO_WATER',              'RO water system',            'UTILITIES', '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR"]'),
('PIPED_GAS',             'Piped gas',                  'UTILITIES', '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR"]'),
('RAINWATER_HARVESTING',  'Rainwater harvesting',       'UTILITIES', '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR"]'),
('SOLAR_POWER',           'Solar power',                'UTILITIES', '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","OFFICE","WAREHOUSE"]'),
('ELECTRICITY_CONNECTION','Electricity connection',     'UTILITIES', '["PLOT","AGRICULTURAL_LAND"]'),
('IRRIGATION',            'Irrigation facility',        'UTILITIES', '["AGRICULTURAL_LAND"]'),
-- Security
('GATED',                 'Gated community',            'SECURITY',  '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","PLOT"]'),
('SECURITY_GUARD',        '24x7 security',              'SECURITY',  '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","SHOP","OFFICE","WAREHOUSE","SHOWROOM"]'),
('CCTV',                  'CCTV surveillance',          'SECURITY',  '["APARTMENT","VILLA","BUILDER_FLOOR","SHOP","OFFICE","WAREHOUSE","SHOWROOM"]'),
('INTERCOM',              'Intercom',                   'SECURITY',  '["APARTMENT","VILLA","BUILDER_FLOOR"]'),
('FIRE_SAFETY',           'Fire safety',                'SECURITY',  '["APARTMENT","SHOP","OFFICE","WAREHOUSE","SHOWROOM"]'),
-- Building
('LIFT',                  'Lift',                       'BUILDING',  '["APARTMENT","BUILDER_FLOOR","SHOP","OFFICE","SHOWROOM"]'),
('PARKING',               'Parking',                    'BUILDING',  '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","SHOP","OFFICE","WAREHOUSE","SHOWROOM"]'),
('VISITOR_PARKING',       'Visitor parking',            'BUILDING',  '["APARTMENT","OFFICE","SHOWROOM"]'),
('MAINTENANCE_STAFF',     'Maintenance staff',          'BUILDING',  '["APARTMENT","OFFICE"]'),
('WHEELCHAIR_ACCESS',     'Wheelchair access',          'BUILDING',  '["APARTMENT","SHOP","OFFICE","SHOWROOM"]'),
('CENTRAL_AC',            'Central air conditioning',   'BUILDING',  '["OFFICE","SHOWROOM","SHOP"]'),
('LOADING_AREA',          'Loading / unloading area',   'BUILDING',  '["WAREHOUSE","SHOWROOM"]'),
('MAIN_ROAD_FACING',      'Main road facing',           'BUILDING',  '["SHOP","SHOWROOM","WAREHOUSE","PLOT"]'),
-- Lifestyle
('CLUBHOUSE',             'Clubhouse',                  'LIFESTYLE', '["APARTMENT","VILLA"]'),
('GYM',                   'Gym',                        'LIFESTYLE', '["APARTMENT","VILLA"]'),
('SWIMMING_POOL',         'Swimming pool',              'LIFESTYLE', '["APARTMENT","VILLA"]'),
('PARK',                  'Park / garden',              'LIFESTYLE', '["APARTMENT","INDEPENDENT_HOUSE","VILLA","BUILDER_FLOOR","PLOT"]'),
('KIDS_PLAY_AREA',        'Children''s play area',      'LIFESTYLE', '["APARTMENT","VILLA"]'),
('COMMUNITY_HALL',        'Community hall',             'LIFESTYLE', '["APARTMENT","VILLA"]'),
('TEMPLE',                'Temple in premises',         'LIFESTYLE', '["APARTMENT","VILLA","PLOT"]'),
-- Workplace
('CAFETERIA',             'Cafeteria',                  'WORKPLACE', '["OFFICE"]'),
('CONFERENCE_ROOM',       'Conference room',            'WORKPLACE', '["OFFICE"]')
ON DUPLICATE KEY UPDATE label = VALUES(label), category = VALUES(category), applicable_types = VALUES(applicable_types);
