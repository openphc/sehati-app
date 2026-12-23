-- Demo seed (only with SEHATI_DEMO_SEED=true): the five demo patients, with the names Raqeem seeds for the same
-- national IDs. Every PIN is 1234 (AD-10: no real security); never use this seed outside the local demo.
-- A placeholder already created by a CCE delivery (source 'cce', no PIN) gets its name and PIN here, and its notices
-- become visible at sign-in.
INSERT INTO sh_patient (id, national_id, given_name, family_name, pin, source) VALUES
    ('5e4a7c20-1001-4b3e-8d21-7a0c3f000001', 'NID-SA-1001', 'Ahmed',    'Alotaibi',  '{noop}1234', 'seed'),
    ('5e4a7c20-1002-4b3e-8d21-7a0c3f000002', 'NID-SA-1002', 'Noura',    'Alshehri',  '{noop}1234', 'seed'),
    ('5e4a7c20-1003-4b3e-8d21-7a0c3f000003', 'NID-SA-1003', 'Khalid',   'Alzahrani', '{noop}1234', 'seed'),
    ('5e4a7c20-1004-4b3e-8d21-7a0c3f000004', 'NID-SA-1004', 'Maha',     'Alqahtani', '{noop}1234', 'seed'),
    ('5e4a7c20-1005-4b3e-8d21-7a0c3f000005', 'NID-SA-1005', 'Abdullah', 'Alghamdi',  '{noop}1234', 'seed')
ON CONFLICT (national_id) DO UPDATE
    SET given_name = EXCLUDED.given_name, family_name = EXCLUDED.family_name, pin = EXCLUDED.pin;
