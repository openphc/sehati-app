-- CCE on dev: deliver PATIENT_APP alerts straight to Sehati, in-cluster (like the OpenMRS receiver adaptor's row).
-- Run against dev's ccedb after Sehati is up. Replace <SEHATI_INBOUND_TOKEN> with the value in sehati-secrets.
-- Undo: delete the two rows (mapping first).
BEGIN;
INSERT INTO receiver_adaptor (id, name, status, definition, config, created_at, updated_at)
VALUES (gen_random_uuid(), 'sehati-app', 'ACTIVE',
        jsonb_build_object(
            'resourceType', 'Endpoint', 'name', 'sehati-app', 'status', 'active',
            'address', 'http://sehati.sehati.svc.cluster.local:8080/sehati/fhir',
            'payloadType', jsonb_build_array(jsonb_build_object('text', 'FHIR R4')),
            'connectionType', jsonb_build_object(
                'system', 'http://terminology.hl7.org/CodeSystem/endpoint-connection-type', 'code', 'hl7-fhir-rest')),
        jsonb_build_object('authHeader', 'Authorization', 'authValue', 'Bearer <SEHATI_INBOUND_TOKEN>'),
        now(), now());
INSERT INTO destination_adaptor_mapping (id, destination, receiver_adaptor_id, status, created_at, updated_at)
SELECT gen_random_uuid(), 'PATIENT_APP', id, 'ACTIVE', now(), now() FROM receiver_adaptor WHERE name = 'sehati-app';
COMMIT;
