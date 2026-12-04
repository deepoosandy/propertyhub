-- Reference data: launch cities are rows, never code conditions. Idempotent upserts keyed on
-- natural keys (state code, city slug, city + locality slug); public_ids are fixed.
-- Locality list is an initial curation and pending business confirmation.

INSERT INTO states (code, name)
VALUES ('UP', 'Uttar Pradesh')
ON DUPLICATE KEY UPDATE name = VALUES(name);

INSERT INTO cities (public_id, state_id, name, slug, is_active, latitude, longitude, sort_order)
SELECT v.public_id, s.id, v.name, v.slug, TRUE, v.latitude, v.longitude, v.sort_order
FROM (SELECT '01M8W0AJ2082BKHK5Q85VW9VKB' AS public_id, 'Lucknow' AS name, 'lucknow' AS slug,
             26.846700 AS latitude, 80.946200 AS longitude, 10 AS sort_order
      UNION ALL
      SELECT '01M8W0AJ21HW8S2SX2W0WAKJGH', 'Balrampur', 'balrampur', 27.430700, 82.180500, 20) v
JOIN states s ON s.code = 'UP'
ON DUPLICATE KEY UPDATE name = VALUES(name), latitude = VALUES(latitude),
                        longitude = VALUES(longitude), sort_order = VALUES(sort_order);

INSERT INTO localities (public_id, city_id, name, slug, pincode, is_active)
SELECT v.public_id, c.id, v.name, v.slug, v.pincode, TRUE
FROM (SELECT '01M8W0AJ22NGT47VB7K5MAJJX2' AS public_id, 'lucknow' AS city_slug,
             'Gomti Nagar' AS name, 'gomti-nagar' AS slug, '226010' AS pincode
      UNION ALL SELECT '01M8W0AJ2341ZT750ESZ8ETRAZ', 'lucknow', 'Hazratganj', 'hazratganj', '226001'
      UNION ALL SELECT '01M8W0AJ24KD4A28ANDKCD6B18', 'lucknow', 'Indira Nagar', 'indira-nagar', '226016'
      UNION ALL SELECT '01M8W0AJ25MDNGSVZMBPPF24Y2', 'lucknow', 'Aliganj', 'aliganj', '226024'
      UNION ALL SELECT '01M8W0AJ2696P4X383KZVQG1A1', 'lucknow', 'Alambagh', 'alambagh', '226005'
      UNION ALL SELECT '01M8W0AJ279AM6ZDJ0927ZSJ4J', 'lucknow', 'Jankipuram', 'jankipuram', '226021'
      UNION ALL SELECT '01M8W0AJ28BMVK4MZ0JY7Z6GXC', 'balrampur', 'Civil Lines', 'civil-lines', '271201'
      UNION ALL SELECT '01M8W0AJ29YJCHXYT404DG6MQZ', 'balrampur', 'Station Road', 'station-road', '271201'
     ) v
JOIN cities c ON c.slug = v.city_slug
ON DUPLICATE KEY UPDATE name = VALUES(name), pincode = VALUES(pincode);
