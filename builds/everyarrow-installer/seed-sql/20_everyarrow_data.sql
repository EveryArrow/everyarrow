\set ON_ERROR_STOP on

-- Canonical EveryArrow bootstrap data from New-Monolith.
-- Excludes credentials, principals, customers, connections, logs, executions, and operational pipeline data.

BEGIN;

--
-- PostgreSQL database dump
--

\restrict 8yA3rTXp5ltFbB7r8hZkHaHVjHZs7INBxedn44ikNxYLq5fgl9q6O3yig1ZTw0C

-- Dumped from database version 17.8
-- Dumped by pg_dump version 17.8

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Data for Name: capability; Type: TABLE DATA; Schema: app_security; Owner: -
--

INSERT INTO app_security.capability (id, console_id, capability_name, capability_namespace, source_secured_object_type_name, source_secured_item, scope, description, created_at, updated_at, created_by_id, last_updated_by_id, is_active_row, source_secured_object_type_id) VALUES
	
	
	('f5d1bcd5-f795-48ed-85ad-81f4187ba9c9', '608c54d7-34df-4d5c-ab8a-e08643193924', 'pipeline_metadata.*', 'pipeline_metadata', 'Pipeline Metadata', '*', 'APPLICATION', NULL, '2025-05-29 15:36:28.950273+00', '2025-05-29 15:36:28.950273+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '504bea1d-5df8-4919-89d8-834b29551887'),
	('88fc46a0-38b2-49bb-a39a-4202ac40619a', '608c54d7-34df-4d5c-ab8a-e08643193924', 'service_call.*', 'service_call', 'Service Call', '*', 'APPLICATION', NULL, '2025-06-01 17:49:47.436669+00', '2025-06-01 17:49:47.436669+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '60c15d79-b429-4d91-93ee-52d0e27e3fe1'),
	('37c79822-ccd6-4142-83fe-f7aba59eceee', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.create_group', 'perch', 'service', 'perch_dev.perch.create_group', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('5946f8a7-6d42-4a68-8d60-f3fd74f0993f', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.create_job', 'perch', 'service', 'perch_dev.perch.create_job', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('ebf4cac1-68a2-4bdc-aa33-dffc3672869f', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.end_group', 'perch', 'service', 'perch_dev.perch.end_group', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('f9df19c6-807f-4547-9876-5c776c80c87a', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.end_job', 'perch', 'service', 'perch_dev.perch.end_job', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('15f13e02-0a3f-4930-8465-006806f311a7', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.get_environments', 'perch', 'service', 'perch_dev.perch.get_environments', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('39f147ed-aa50-4ad3-a5b6-af4750416efa', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.get_group_by_name', 'perch', 'service', 'perch_dev.perch.get_group_by_name', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('21dd7b19-6e2a-4d62-a340-6a85be9cb42c', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.get_instrument_executions', 'perch', 'service', 'perch_dev.perch.get_instrument_executions', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('a40341f3-9e5f-4da8-8f18-f6a32de636d4', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.get_job_by_name', 'perch', 'service', 'perch_dev.perch.get_job_by_name', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('df4ef140-b3f2-4d43-84b1-aa43594d29c3', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.start_group', 'perch', 'service', 'perch_dev.perch.start_group', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('0b5fb9ca-42de-4e0a-9f95-01f4d43270fd', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.start_job', 'perch', 'service', 'perch_dev.perch.start_job', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('abcdace2-a3dc-4e74-af52-413bf298a879', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'plugin.perch', 'plugin', 'service', 'plugin:perch', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('c87cd8a4-e260-410f-9717-03a9d7168580', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'plugin.security', 'plugin', 'service', 'plugin:security', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('835a2792-0417-449f-b065-7185ec56869e', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'security.access_control.application_select_all', 'security', 'service', 'security_dev.public.application_select_all', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-05-09 16:45:32.100256+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', false, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('79186660-bc83-4095-a503-b399e87f7790', 'bb1cc80b-1e92-40fa-bff2-88b9021dc9bf', 'service_call.*', 'service_call', 'Service Call', '*', 'APPLICATION', NULL, '2025-06-05 12:31:21.557756+00', '2025-06-05 12:31:21.557756+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, 'fc487822-1ab1-404c-bcab-b2f5b7fb542d'),
	('d41c7f0c-3cfc-4617-a184-f260daf87489', 'bde1c6d1-7bf6-465c-9333-e937eedb6464', 'service_call.*', 'service_call', 'Service Call', '*', 'APPLICATION', 'Foundry event/query service routes.', '2026-04-30 16:57:17.82349+00', '2026-04-30 16:57:17.82349+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '4ef26f65-5bc9-495c-83e5-502e99772b90'),
	('941536c8-10cd-488b-ac26-cdfb928e26b2', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.create_task', 'perch', 'service', 'perch_dev.perch.create_task', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-07-05 15:04:13.407031+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('d39d6d4f-a385-4a96-ab25-56ca6390b996', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.end_task', 'perch', 'service', 'perch_dev.perch.end_task', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-07-05 15:04:13.407031+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('b742704b-3673-4929-a8c3-c7ce08a9a9d3', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.get_task_by_name', 'perch', 'service', 'perch_dev.perch.get_task_by_name', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-07-05 15:04:13.407031+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('313bbc10-90d5-4960-acc7-082936f00cd9', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'perch.telemetry.start_task', 'perch', 'service', 'perch_dev.perch.start_task', 'APPLICATION', 'ServiceCall service type', '2026-05-09 16:45:32.100256+00', '2026-07-05 15:04:13.407031+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, '90ab59f2-fae6-4322-91aa-ad786e055254'),
	('ff9c59c5-9785-4f96-9ab9-6f6ad24a5e6a', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'add_messages_to_task', 'add_messages_to_task', 'Service Call', 'add_messages_to_task', 'APPLICATION', 'Allow service worker to append task messages from runner instrumentation.', '2026-07-05 15:04:13.407031+00', '2026-07-05 15:04:13.407031+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, NULL),
	('29844e4a-85bf-42f3-99d9-067823303abc', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'add_statistics_to_job', 'add_statistics_to_job', 'Service Call', 'add_statistics_to_job', 'APPLICATION', 'Allow service worker to append job statistics from runner instrumentation.', '2026-07-05 15:04:13.407031+00', '2026-07-05 15:04:13.407031+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, NULL),
	('52cdc56e-059b-4fe0-a444-438f188365b2', '61a6a1b3-5596-4f32-bb30-34329b97ba31', 'add_statistics_to_task', 'add_statistics_to_task', 'Service Call', 'add_statistics_to_task', 'APPLICATION', 'Allow service worker to append task statistics from runner instrumentation.', '2026-07-05 15:04:13.407031+00', '2026-07-05 15:04:13.407031+00', '25515994-e3f3-440a-ae42-dcf67e76d7eb', '25515994-e3f3-440a-ae42-dcf67e76d7eb', true, NULL),
	('d6f70366-bac3-4b36-996a-42ca98edf438', NULL, 'event_manager.api.execution_credit_status', 'event_manager.api', 'Service Call', 'event_manager.api.execution_credit_status', 'CUSTOMER', 'Read execution-credit status', '2026-07-15 10:38:23.789926+00', '2026-07-15 10:38:23.789926+00', NULL, NULL, true, NULL),
	('b6c7927a-01b8-47b7-a49e-8519500eff0a', NULL, 'event_manager.api.execution_usage_summary', 'event_manager.api', 'Service Call', 'event_manager.api.execution_usage_summary', 'CUSTOMER', 'Read execution-credit usage summary', '2026-07-15 10:38:23.789926+00', '2026-07-15 10:38:23.789926+00', NULL, NULL, true, NULL);


--
-- Data for Name: role_template; Type: TABLE DATA; Schema: app_security; Owner: -
--

INSERT INTO app_security.role_template (id, template_key, display_name, default_role_name, scope, description, system_managed, ux_visible, assignable_in_ux, mutable_in_ux, max_active_assignments, created_at, updated_at, is_active_row) VALUES
	('51cc5d76-47d7-4fcb-b6ac-81848270abad', 'EVERYARROW_ADMIN', 'EveryArrow Admin', 'EveryArrow Admin', 'PLATFORM', 'Hidden platform/root role for the security hook layer. Exactly one active assignment is allowed.', true, false, false, false, 1, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('c2ad9c54-9d2c-46cc-a7df-d1c2d67a3656', 'INSTALLATION_OWNER', 'Installation Owner', 'Installation Owner', 'CUSTOMER', 'Administrative access constrained to one EveryArrow installation and customer boundary.', true, false, false, false, 1, '2026-07-29 00:00:00+00', '2026-07-29 00:00:00+00', true),
	('36b11111-1111-4111-8111-111111111111', 'BILLING_MANAGER', 'Billing Manager', 'Billing Manager', 'CUSTOMER', 'Customer billing owner with read-only access to execution-credit status and usage summaries.', true, true, true, false, 1, '2026-08-03 00:00:00+00', '2026-08-03 00:00:00+00', true),
	('66f1dde2-01ab-4f2b-a776-4d2447e4af98', 'SYSADMIN', 'SysAdmin', 'SysAdmin', 'GLOBAL', 'Full administrative access for a customer/console operating boundary.', true, true, true, false, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('1fdf99ec-38a6-4e04-8f01-e80c82dc42f9', 'APP_ADMIN', 'Console Administrator', 'Console Administrator', 'CONSOLE', 'Console administrator role template that can manage console-level users and roles.', true, true, true, true, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('78b750e1-3983-4635-bea5-abda9410ad66', 'BILLING_ADMIN', 'Billing Administrator', 'Billing Administrator', 'CLIENT', 'Billing and account administration role template.', true, true, true, true, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('6d3aab78-c940-458d-87ae-0e46abe3dee0', 'VIEWER', 'Viewer', 'Viewer', 'CONSOLE', 'Read-only console access template.', true, true, true, true, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('9fb06ab7-69ff-4337-9fd3-ebb8d5c1b9f5', 'SERVICE_WORKER', 'Service Worker', 'Service Worker', 'PRODUCT', 'Non-human service worker role template.', true, false, false, false, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('a78ca1d3-2b8c-4670-af03-c43bc90a5de3', 'DATA_PIPELINE_ADMIN', 'Data Pipeline Administrator', 'Data Pipeline Administrator', 'PRODUCT', 'Administrative template for pipeline operations.', true, true, true, true, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('4f98cf54-c346-425a-9b93-c295bea65afd', 'DATA_PIPELINE_OPERATOR', 'Data Pipeline Operator', 'Data Pipeline Operator', 'PRODUCT', 'Execution template for pipeline operations.', true, true, true, true, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('2a773eec-ecef-4267-8432-dc0db9b38962', 'EVENT_MANAGER_ADMIN', 'Event Manager Administrator', 'Event Manager Administrator', 'PRODUCT', 'Administrative template for Event Manager and generated API operations.', true, true, true, true, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true),
	('c8d5d8d0-747b-43f1-bb06-37392cb9a56b', 'FOUNDRY_ADMIN', 'Foundry Administrator', 'Foundry Administrator', 'CONSOLE', 'Administrative template for Foundry generation surfaces.', true, true, true, true, NULL, '2026-06-08 22:10:53.500849+00', '2026-06-08 22:10:53.500849+00', true);


--
-- Data for Name: server_strategies; Type: TABLE DATA; Schema: connector; Owner: -
--

INSERT INTO connector.server_strategies (id, supported_server_id, name, path, type, is_default) VALUES
	(30, 14, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.gcs.writer.strategy.CSVReadStrategy', 'write', true),
	(31, 15, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.ftp.writer.strategy.CSVReadStrategy', 'write', true),
	(32, 16, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.sftp.writer.strategy.CSVReadStrategy', 'write', true),
	(33, 17, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.googledrive.writer.strategy.CSVReadStrategy', 'write', true),
	(34, 18, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.localfile.writer.strategy.CSVReadStrategy', 'write', true),
	(36, 8, 'QueryStrategy', 'com.everyarrow.dittoe.io.api.servers.bigquery.reader.strategy.QueryStrategy', 'read', true),
	(37, 8, 'AvroRowsReader', 'com.everyarrow.dittoe.io.api.servers.bigquery.reader.strategy.AvroRowsReader', 'read', false),
	(38, 8, 'DataStoreStrategy', 'com.everyarrow.dittoe.io.api.servers.bigquery.writer.strategy.DataStoreStrategy', 'write', true),
	(8, 22, 'InsertDoNothingOnConflictStrategy', 'com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.InsertDoNothingOnConflictStrategy', 'write', false),
	(1, 22, 'Select', 'com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy.SelectStrategy', 'read', true),
	(35, 19, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy', 'write', true),
	(39, 24, 'Merge', 'com.everyarrow.dittoe.io.database.servers.mssql.writer.strategy.MergeStrategy', 'write', true),
	(3, 22, 'Copy', 'com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.CopyStrategy', 'write', false),
	(4, 24, 'Select', 'com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy.SelectStrategy', 'read', true),
	(5, 20, 'Select', 'com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy.SelectStrategy', 'read', true),
	(7, 23, 'Select', 'com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy.SelectStrategy', 'read', true),
	(6, 21, 'Select', 'com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy.SelectStrategy', 'read', true),
	(9, 22, 'InsertOrUpdateStrategy', 'com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.InsertOrUpdateStrategy', 'write', false),
	(10, 22, 'UpsertOnConflictStrategy', 'com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy.UpsertOnConflictStrategy', 'write', true),
	(22, 16, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.sftp.reader.strategy.CSVReadStrategy', 'read', true),
	(15, 9, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.dropbox.reader.strategy.CSVReadStrategy', 'read', true),
	(16, 10, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.ibm.reader.strategy.CSVReadStrategy', 'read', true),
	(17, 11, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.azure.reader.strategy.CSVReadStrategy', 'read', true),
	(18, 12, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.digitalocean.reader.strategy.CSVReadStrategy', 'read', true),
	(20, 14, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.gcs.reader.strategy.CSVReadStrategy', 'read', true),
	(21, 15, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.ftp.reader.strategy.CSVReadStrategy', 'read', true),
	(23, 17, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.googledrive.reader.strategy.CSVReadStrategy', 'read', true),
	(24, 18, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.localfile.reader.strategy.CSVReadStrategy', 'read', true),
	(25, 19, 'CSVReadStrategy', 'com.everyarrow.dittoe.io.file.servers.s3.reader.strategy.CSVReadStrategy', 'read', true),
	(26, 9, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.dropbox.writer.strategy.CSVReadStrategy', 'write', true),
	(27, 10, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.ibm.writer.strategy.CSVReadStrategy', 'write', true),
	(28, 11, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.azure.writer.strategy.CSVReadStrategy', 'write', true),
	(29, 12, 'CSVWriteStrategy', 'com.everyarrow.dittoe.io.file.servers.digitalocean.writer.strategy.CSVReadStrategy', 'write', true);


--
-- Data for Name: supported_server_properties; Type: TABLE DATA; Schema: connector; Owner: -
--

INSERT INTO connector.supported_server_properties (id, supported_server_id, property_key, display_name, default_value, is_required, order_id, is_protected) VALUES
	(66, 24, 'port', 'Port', '1433', true, 2, false),
	(67, 24, 'database', 'Database', 'master', true, 3, false),
	(68, 24, 'user', 'User', 'sa', true, 4, false),
	(69, 24, 'host', 'Host', NULL, true, 1, false),
	(51, 20, 'account', 'Account', NULL, true, 2, false),
	(44, 19, 's3SecretKey', 'Secret Key', NULL, true, 2, true),
	(53, 20, 'database', 'Database', NULL, true, 4, false),
	(54, 20, 'warehouse', 'Warehouse', NULL, true, 5, false),
	(55, 20, 'role', 'Role', NULL, true, 6, false),
	(57, 22, 'port', 'Port', '5432', true, 2, false),
	(58, 22, 'database', 'Database', 'postgres', true, 3, false),
	(59, 22, 'user', 'User', 'postgres', true, 4, true),
	(63, 23, 'database', 'Database', 'mysql', true, 3, false),
	(64, 23, 'user', 'User', 'root', true, 4, false),
	(45, 19, 's3Region', 'Region', 'us-east-1', true, 4, false),
	(27, 12, 'doSpacesEndpoint', 'Endpoint', NULL, true, 4, false),
	(28, 12, 'doSpacesBucket', 'Bucket', NULL, true, 5, false),
	(29, 12, 'doSpacesObject', 'Object', NULL, true, 6, false),
	(30, 14, 'gcsProjectId', 'Project Id', NULL, true, 1, false),
	(31, 14, 'gcsCredentialsJson', 'Credentials Json', NULL, true, 2, false),
	(32, 11, 'azureAccountName', 'Account Name', NULL, true, 1, false),
	(73, 8, 'project', 'Project', NULL, true, 2, false),
	(75, 8, 'dataset', 'Dataset', NULL, false, 3, false),
	(34, 11, 'azureContainer', 'Container', NULL, true, 3, false),
	(35, 15, 'ftpHost', 'Host', NULL, true, 1, false),
	(36, 15, 'ftpPort', 'Port', NULL, true, 2, false),
	(37, 15, 'ftpUser', 'User', NULL, true, 3, false),
	(8, 8, 'key', 'Key', NULL, true, 1, true),
	(39, 16, 'sftpHost', 'Host', NULL, true, 1, false),
	(40, 16, 'sftpPort', 'Port', NULL, true, 2, false),
	(41, 16, 'sftpUser', 'User', NULL, true, 3, false),
	(74, 19, 'bucket', 'Bucket', NULL, true, 5, false),
	(76, 19, 's3Prefix', 'Object Prefix', NULL, false, 6, false),
	(77, 19, 's3SessionToken', 'Session Token', NULL, false, 3, true),
	(61, 23, 'host', 'Host', NULL, true, 1, false),
	(46, 17, 'googleDriveCredentialsJson', 'Credentials Json', NULL, true, 1, false),
	(47, 17, 'googleDriveApplicationName', 'Application Name', NULL, true, 2, false),
	(48, 17, 'googleDriveFileId', 'File Id', NULL, true, 3, false),
	(49, 18, 'path', 'Path', NULL, true, 1, false),
	(50, 20, 'user', 'User', NULL, true, 1, false),
	(11, 10, 'ibmServiceInstanceId', 'Service Instance Id', NULL, true, 2, false),
	(12, 10, 'ibmRegion', 'Region', NULL, true, 3, false),
	(13, 10, 'ibmEndpointUrl', 'Endpoint Url', NULL, true, 4, false),
	(14, 10, 'ibmBucket', 'Bucket', NULL, true, 5, false),
	(15, 10, 'ibmObject', 'Object', NULL, true, 6, false),
	(16, 21, 'oracleTenancy', 'Tenancy', NULL, true, 1, false),
	(17, 21, 'oracleUser', 'User', NULL, true, 2, false),
	(18, 21, 'oracleFingerprint', 'Fingerprint', NULL, true, 3, false),
	(20, 21, 'oracleRegion', 'Region', NULL, true, 5, false),
	(21, 21, 'oracleNamespace', 'Namespace', NULL, true, 6, false),
	(22, 21, 'oracleBucket', 'Bucket', NULL, true, 7, false),
	(23, 21, 'oracleObject', 'Object', NULL, true, 8, false),
	(26, 12, 'doSpacesRegion', 'Region', NULL, true, 3, false),
	(56, 22, 'host', 'Host', 'localhost', true, 1, true),
	(52, 20, 'password', 'Password', NULL, true, 3, true),
	(71, 24, 'encrypted', 'Encrypted', 'true', false, 6, false),
	(33, 11, 'azureAccountKey', 'Account Key', NULL, true, 2, false),
	(38, 15, 'ftpPassword', 'Password', NULL, true, 4, false),
	(42, 16, 'sftpPassword', 'Password', NULL, true, 4, false),
	(72, 24, 'trustServerCertificate', 'Trust Server Certificate', 'true', false, 7, false),
	(9, 9, 'dropboxAccessToken', 'Access Token', NULL, true, 1, false),
	(10, 10, 'ibmApiKey', 'Api Key', NULL, true, 1, false),
	(19, 21, 'oraclePrivateKey', 'Private Key', NULL, true, 4, false),
	(24, 12, 'doSpacesAccessKey', 'Access Key', NULL, true, 1, false),
	(25, 12, 'doSpacesSecretKey', 'Secret Key', NULL, true, 2, false),
	(60, 22, 'password', 'Password', NULL, true, 5, true),
	(65, 23, 'password', 'Password', NULL, true, 5, true),
	(62, 23, 'port', 'Port', '3306', true, 2, false),
	(70, 24, 'password', 'Password', NULL, true, 5, true),
	(43, 19, 's3AccessKey', 'Access Key', NULL, true, 1, true);


--
-- Data for Name: supported_servers; Type: TABLE DATA; Schema: connector; Owner: -
--

INSERT INTO connector.supported_servers (id, name, icon, type, show_in_console, is_ready, is_review_required, is_source, is_target) VALUES
	(93, 'Citrix ShareFile', 'FaServer', 'File', true, false, true, true, true),
	(7, 'Salesforce', 'SiSalesforce', 'API', true, true, false, true, true),
	(8, 'BigQuery', 'SiGooglecloud', 'API', true, true, false, true, true),
	(9, 'Dropbox', 'SiDropbox', 'File', true, true, false, true, true),
	(10, 'Ibm', 'SiIbm', 'File', true, true, false, true, true),
	(11, 'Azure', 'SiMicrosoftazure', 'File', true, true, false, true, true),
	(12, 'DigitalOcean', 'SiDigitalocean', 'File', true, true, false, true, true),
	(14, 'GCS', 'SiGooglecloud', 'File', true, true, false, true, true),
	(15, 'FTP', 'FaServer', 'File', true, true, false, true, true),
	(16, 'SFTP', 'FaServer', 'File', true, true, false, true, true),
	(17, 'GoogleDrive', 'SiGoogledrive', 'File', true, true, false, true, true),
	(19, 'S3', 'SiAmazons3', 'File', true, true, false, true, true),
	(20, 'Snowflake', 'SiSnowflake', 'Database', true, true, false, true, true),
	(21, 'Oracle', 'SiOracle', 'Database', true, true, false, true, true),
	(22, 'PostgreSQL', 'SiPostgresql', 'Database', true, true, false, true, true),
	(23, 'MySQL', 'SiMysql', 'Database', true, true, false, true, true),
	(24, 'MSSQL', 'SiServer', 'Database', true, true, false, true, true),
	(18, 'LocalFile', 'FaFile', 'File', true, true, false, true, true),
	(25, 'Ably', 'FaServer', 'Stream', true, false, true, true, true),
	(26, 'ActiveMQ Artemis', 'FaServer', 'Stream', true, false, true, true, true),
	(27, 'ActiveMQ Classic', 'FaServer', 'Stream', true, false, true, true, true),
	(28, 'Adobe Analytics', 'FaServer', 'API', true, false, true, true, false),
	(29, 'ADP', 'FaServer', 'API', true, false, true, true, false),
	(30, 'Adyen', 'FaServer', 'API', true, false, true, true, false),
	(31, 'Affirm', 'FaServer', 'API', true, false, true, true, false),
	(32, 'Airtable', 'FaServer', 'API', true, false, true, true, false),
	(33, 'Akamai/Linode Object Storage', 'FaServer', 'File', true, true, true, true, true),
	(34, 'Alibaba Cloud ApsaraMQ for Kafka', 'SiAlibabacloud', 'Stream', true, false, true, true, true),
	(35, 'Alibaba Cloud ApsaraMQ for RocketMQ', 'SiAlibabacloud', 'Stream', true, false, true, true, true),
	(36, 'Alibaba Cloud NAS', 'SiAlibabacloud', 'File', true, true, true, true, true),
	(37, 'Alibaba Cloud Object Storage Service (OSS)', 'SiAlibabacloud', 'File', true, true, true, true, true),
	(38, 'Amazon Aurora MySQL', 'SiMysql', 'Database', true, true, true, true, true),
	(39, 'Amazon Aurora PostgreSQL', 'SiPostgresql', 'Database', true, true, true, true, true),
	(40, 'Amazon EFS', 'FaServer', 'File', true, true, true, true, true),
	(41, 'Amazon EventBridge', 'FaServer', 'Stream', true, false, true, true, true),
	(42, 'Amazon FSx for NetApp ONTAP', 'FaServer', 'File', true, true, true, true, true),
	(43, 'Amazon FSx for OpenZFS', 'FaServer', 'File', true, true, true, true, true),
	(44, 'Amazon FSx for Windows File Server', 'FaServer', 'File', true, false, true, true, true),
	(45, 'Amazon Kinesis Data Firehose', 'FaStream', 'Stream', true, false, true, true, true),
	(46, 'Amazon Kinesis Data Streams', 'FaStream', 'Stream', true, false, true, true, true),
	(47, 'Amazon MSK', 'FaStream', 'Stream', true, false, true, true, true),
	(48, 'Amazon Redshift', 'FaServer', 'Database', true, true, true, true, true),
	(49, 'Amazon Simple Storage Service (S3)', 'SiAmazons3', 'File', true, true, true, true, true),
	(50, 'Amazon SQS', 'FaServer', 'Stream', true, false, true, true, true),
	(51, 'Amazon Web Services (general)', 'SiAmazons3', 'API', true, false, true, true, false),
	(52, 'Amazon WorkDocs', 'FaServer', 'File', true, false, true, true, true),
	(53, 'Amplitude', 'FaServer', 'API', true, false, true, true, false),
	(54, 'Apache Derby (Client)', 'FaServer', 'Database', true, true, true, true, true),
	(55, 'Apache Derby (Embedded)', 'FaServer', 'Database', true, true, true, true, true),
	(56, 'Apache Drill', 'FaServer', 'Database', true, true, true, true, true),
	(57, 'Apache Druid', 'FaServer', 'Database', true, true, true, true, true),
	(58, 'Apache Druid (repeat)', 'FaServer', 'Database', true, true, true, true, true),
	(59, 'Apache Hive', 'FaServer', 'Database', true, true, true, true, true),
	(60, 'Apache Ignite', 'FaServer', 'Database', true, true, true, true, true),
	(61, 'Apache Impala', 'FaServer', 'Database', true, true, true, true, true),
	(62, 'Apache Kafka', 'FaStream', 'Stream', true, false, true, true, true),
	(63, 'Apache Kylin', 'FaServer', 'Database', true, true, true, true, true),
	(64, 'Apache Phoenix (HBase)', 'FaServer', 'Database', true, true, true, true, true),
	(65, 'Apache Pinot', 'FaServer', 'Database', true, true, true, true, true),
	(66, 'Apache Pulsar', 'FaStream', 'Stream', true, false, true, true, true),
	(67, 'Asana', 'FaServer', 'API', true, false, true, true, false),
	(68, 'Auth0', 'FaServer', 'API', true, false, true, true, false),
	(69, 'Authorize.Net', 'FaServer', 'API', true, false, true, true, false),
	(70, 'AWS IoT Core', 'FaServer', 'Stream', true, false, true, true, true),
	(71, 'AWS Transfer Family (to S3/EFS)', 'SiAmazons3', 'File', true, false, true, true, true),
	(72, 'Azure Blob SFTP (on ADLS Gen2)', 'FaServer', 'File', true, false, true, true, true),
	(73, 'Azure Data Lake Storage Gen2 (Blob with HNS)', 'FaServer', 'File', true, true, true, true, true),
	(74, 'Azure Event Grid', 'FaServer', 'Stream', true, false, true, true, true),
	(75, 'Azure Event Hubs (Kafka endpoint)', 'FaStream', 'Stream', true, false, true, true, true),
	(76, 'Azure Event Hubs (native)', 'FaStream', 'Stream', true, false, true, true, true),
	(77, 'Azure Files', 'FaServer', 'File', true, true, true, true, true),
	(78, 'Azure IoT Hub', 'FaServer', 'Stream', true, false, true, true, true),
	(79, 'Azure NetApp Files', 'FaServer', 'File', true, true, true, true, true),
	(80, 'Azure Service Bus (Queues & Topics)', 'FaServer', 'Stream', true, false, true, true, true),
	(81, 'Azure SignalR Service', 'FaServer', 'Stream', true, false, true, true, true),
	(82, 'Azure Synapse (SQL)', 'FaServer', 'Database', true, true, true, true, true),
	(83, 'Backblaze B2 Cloud Storage (S3 Compatible)', 'SiAmazons3', 'File', true, true, true, true, true),
	(84, 'BambooHR', 'FaServer', 'API', true, false, true, true, false),
	(85, 'BigCommerce', 'FaServer', 'API', true, false, true, true, false),
	(86, 'BigQuery Storage Write API', 'FaStream', 'Stream', true, false, true, true, true),
	(87, 'Bitbucket Cloud', 'FaServer', 'API', true, false, true, true, false),
	(88, 'Box', 'SiBox', 'API', true, false, true, true, false),
	(89, 'Braintree', 'FaServer', 'API', true, false, true, true, false),
	(90, 'Braze', 'FaServer', 'API', true, false, true, true, false),
	(91, 'Cassandra CDC', 'FaStream', 'Stream', true, false, true, true, true),
	(92, 'CircleCI', 'FaServer', 'API', true, false, true, true, false),
	(94, 'ClickHouse', 'SiClickhouse', 'Database', true, true, true, true, true),
	(95, 'ClickUp', 'FaServer', 'API', true, false, true, true, false),
	(96, 'Cloud Spanner (PostgreSQL dialect)', 'SiPostgresql', 'Database', true, true, true, true, true),
	(97, 'Cloudflare', 'FaServer', 'API', true, false, true, true, false),
	(98, 'Cloudflare R2', 'FaServer', 'File', true, true, true, true, true),
	(99, 'CockroachDB', 'FaServer', 'Database', true, true, true, true, true),
	(100, 'Confluent Cloud (Kafka)', 'FaServer', 'API', true, false, true, true, false),
	(101, 'Cosmos DB Change Feed', 'FaStream', 'Stream', true, false, true, true, true),
	(102, 'CrateDB', 'FaServer', 'Database', true, true, true, true, true),
	(103, 'Databricks', 'FaServer', 'API', true, false, true, true, false),
	(104, 'Databricks SQL', 'FaServer', 'Database', true, true, true, true, true),
	(105, 'Datadog', 'FaServer', 'API', true, false, true, true, false),
	(106, 'DHL', 'FaServer', 'API', true, false, true, true, false),
	(107, 'DigitalOcean Spaces', 'SiDigitalocean', 'File', true, true, true, true, true);
INSERT INTO connector.supported_servers (id, name, icon, type, show_in_console, is_ready, is_review_required, is_source, is_target) VALUES
	(108, 'Discord', 'FaServer', 'API', true, false, true, true, false),
	(109, 'DreamHost DreamObjects', 'FaServer', 'File', true, true, true, true, true),
	(110, 'Dremio / Arrow Flight SQL', 'FaServer', 'Database', true, true, true, true, true),
	(111, 'DuckDB (embedded)', 'FaServer', 'Database', true, true, true, true, true),
	(112, 'Duo Security', 'FaServer', 'API', true, false, true, true, false),
	(113, 'DynamoDB Streams', 'FaStream', 'Stream', true, false, true, true, true),
	(114, 'EasyPost', 'FaServer', 'API', true, false, true, true, false),
	(115, 'Egnyte', 'FaServer', 'File', true, false, true, true, true),
	(116, 'Elasticsearch', 'SiElasticsearch', 'API', true, false, true, true, false),
	(117, 'Elasticsearch SQL', 'SiElasticsearch', 'Database', true, true, true, true, true),
	(118, 'Exasol', 'FaServer', 'Database', true, true, true, true, true),
	(119, 'Exoscale Object Storage', 'FaServer', 'File', true, true, true, true, true),
	(120, 'Facebook Graph/Instagram Graph', 'FaServer', 'API', true, false, true, true, false),
	(121, 'Fastly', 'FaServer', 'API', true, false, true, true, false),
	(122, 'FedEx', 'FaServer', 'API', true, false, true, true, false),
	(123, 'Files.com (SFTP/FTP/FTPS/WebDAV)', 'FaServer', 'File', true, false, true, true, true),
	(124, 'Firebird', 'FaServer', 'Database', true, true, true, true, true),
	(125, 'Freshdesk', 'FaServer', 'API', true, false, true, true, false),
	(126, 'GitHub', 'FaServer', 'API', true, false, true, true, false),
	(127, 'GitLab', 'FaServer', 'API', true, false, true, true, false),
	(128, 'Google Admin SDK', 'FaServer', 'API', true, false, true, true, false),
	(129, 'Google Ads', 'FaServer', 'API', true, false, true, true, false),
	(130, 'Google Analytics Data API', 'FaServer', 'API', true, false, true, true, false),
	(131, 'Google BigQuery', 'FaServer', 'API', true, false, true, true, false),
	(132, 'Google Chat', 'FaServer', 'API', true, false, true, true, false),
	(133, 'Google Cloud AlloyDB', 'SiGooglecloud', 'Database', true, true, true, true, true),
	(134, 'Google Cloud Filestore', 'SiGooglecloud', 'File', true, true, true, true, true),
	(135, 'Google Cloud NetApp Volumes', 'SiGooglecloud', 'File', true, true, true, true, true),
	(136, 'Google Cloud Platform (general)', 'SiGooglecloud', 'API', true, false, true, true, false),
	(137, 'Google Cloud Pub/Sub', 'SiGooglecloud', 'Stream', true, false, true, true, true),
	(138, 'Google Cloud Pub/Sub Lite', 'SiGooglecloud', 'Stream', true, false, true, true, true),
	(139, 'Google Cloud Spanner (GoogleSQL)', 'SiGooglecloud', 'Database', true, true, true, true, true),
	(140, 'Google Drive', 'SiGoogledrive', 'API', true, false, true, true, false),
	(141, 'Google DV360 (Display & Video 360)', 'FaServer', 'API', true, false, true, true, false),
	(142, 'Google Maps Platform', 'FaServer', 'API', true, false, true, true, false),
	(143, 'Grafana Cloud', 'FaServer', 'API', true, false, true, true, false),
	(144, 'Greenhouse', 'FaServer', 'API', true, false, true, true, false),
	(145, 'Greenplum', 'FaServer', 'Database', true, true, true, true, true),
	(146, 'gRPC Streaming', 'FaServer', 'Stream', true, false, true, true, true),
	(147, 'Gusto', 'FaServer', 'API', true, false, true, true, false),
	(148, 'H2', 'FaServer', 'Database', true, true, true, true, true),
	(149, 'HERE Platform', 'FaServer', 'API', true, false, true, true, false),
	(150, 'HSQLDB', 'FaServer', 'Database', true, true, true, true, true),
	(151, 'Huawei Cloud Object Storage Service (OBS)', 'SiHuawei', 'File', true, true, true, true, true),
	(152, 'Huawei Cloud SFS (Scalable File Service)', 'SiHuawei', 'File', true, true, true, true, true),
	(153, 'HubSpot', 'FaServer', 'API', true, false, true, true, false),
	(154, 'IBM Cloud File Storage', 'SiIbm', 'File', true, true, true, true, true),
	(155, 'IBM Cloud Object Storage', 'SiIbm', 'File', true, true, true, true, true),
	(156, 'IBM Db2', 'FaServer', 'Database', true, true, true, true, true),
	(157, 'IBM Informix', 'FaServer', 'Database', true, true, true, true, true),
	(158, 'IBM MQ', 'FaServer', 'Stream', true, false, true, true, true),
	(159, 'IBM Netezza (NPS)', 'FaServer', 'Database', true, true, true, true, true),
	(160, 'IDrive e2', 'FaServer', 'File', true, true, true, true, true),
	(161, 'Impossible Cloud Storage', 'FaServer', 'File', true, true, true, true, true),
	(162, 'InterBase', 'FaServer', 'Database', true, true, true, true, true),
	(163, 'IONOS S3 Object Storage', 'SiAmazons3', 'File', true, true, true, true, true),
	(164, 'Iterable', 'FaServer', 'API', true, false, true, true, false),
	(165, 'Jenkins', 'FaServer', 'API', true, false, true, true, false),
	(166, 'Jira (Cloud)', 'FaServer', 'API', true, false, true, true, false),
	(167, 'Klaviyo', 'FaServer', 'API', true, false, true, true, false),
	(168, 'Lever', 'FaServer', 'API', true, false, true, true, false),
	(169, 'LinkedIn Ads', 'FaServer', 'API', true, false, true, true, false),
	(170, 'Looker', 'FaServer', 'API', true, false, true, true, false),
	(171, 'Magento / Adobe Commerce', 'FaServer', 'API', true, false, true, true, false),
	(172, 'Mailchimp', 'FaServer', 'API', true, false, true, true, false),
	(173, 'Mailgun', 'FaServer', 'API', true, false, true, true, false),
	(174, 'Mapbox', 'SiBox', 'API', true, false, true, true, false),
	(175, 'MariaDB', 'FaServer', 'Database', true, true, true, true, true),
	(176, 'Marketo', 'FaServer', 'API', true, false, true, true, false),
	(177, 'Mercure Hub', 'FaServer', 'Stream', true, false, true, true, true),
	(178, 'Meta (Facebook) Marketing API', 'FaServer', 'API', true, false, true, true, false),
	(179, 'Microsoft Dynamics 365 (Dataverse)', 'FaServer', 'API', true, false, true, true, false),
	(180, 'Microsoft Graph (Azure AD/Teams/365)', 'FaServer', 'API', true, false, true, true, false),
	(181, 'Microsoft OneDrive', 'SiMicrosoftonedrive', 'File', true, false, true, true, true),
	(182, 'Microsoft Power BI', 'FaServer', 'API', true, false, true, true, false),
	(183, 'Microsoft SQL Server / Azure SQL', 'SiServer', 'Database', true, true, true, true, true),
	(184, 'Microsoft Teams (via Graph)', 'FaServer', 'API', true, false, true, true, false),
	(185, 'Miro', 'FaServer', 'API', true, false, true, true, false),
	(186, 'Mixpanel', 'FaServer', 'API', true, false, true, true, false),
	(187, 'Monday.com', 'FaServer', 'API', true, false, true, true, false),
	(188, 'MonetDB', 'FaServer', 'Database', true, true, true, true, true),
	(189, 'MonetDB/e (embedded)', 'FaServer', 'Database', true, true, true, true, true),
	(190, 'MongoDB Change Streams', 'SiMongodb', 'Stream', true, false, true, true, true),
	(191, 'MQTT Brokers (generic)', 'FaDatabase', 'Stream', true, false, true, true, true),
	(192, 'MS Access (UCanAccess)', 'FaServer', 'Database', true, true, true, true, true),
	(193, 'MX', 'FaServer', 'API', true, false, true, true, false),
	(194, 'MySQL Binary Log (CDC)', 'SiMysql', 'Stream', true, false, true, true, true),
	(195, 'NATS JetStream', 'FaStream', 'Stream', true, false, true, true, true),
	(196, 'Netlify', 'FaServer', 'API', true, false, true, true, false),
	(197, 'NetSuite', 'FaServer', 'API', true, false, true, true, false),
	(198, 'New Relic', 'FaServer', 'API', true, false, true, true, false),
	(199, 'Notion', 'FaServer', 'API', true, false, true, true, false),
	(200, 'NuoDB', 'FaServer', 'Database', true, true, true, true, true),
	(201, 'OceanBase (MySQL mode)', 'SiMysql', 'Database', true, true, true, true, true),
	(202, 'Odoo', 'FaServer', 'API', true, false, true, true, false),
	(203, 'Okta', 'FaServer', 'API', true, false, true, true, false),
	(204, 'OneDrive/SharePoint Online', 'SiMicrosoftonedrive', 'API', true, false, true, true, false),
	(205, 'OneLogin', 'FaServer', 'API', true, false, true, true, false),
	(206, 'OpenSearch', 'FaServer', 'API', true, false, true, true, false),
	(207, 'OpenSearch SQL', 'FaServer', 'Database', true, true, true, true, true);
INSERT INTO connector.supported_servers (id, name, icon, type, show_in_console, is_ready, is_review_required, is_source, is_target) VALUES
	(208, 'OpenWeather', 'FaServer', 'API', true, false, true, true, false),
	(209, 'Opsgenie', 'FaServer', 'API', true, false, true, true, false),
	(210, 'Oracle Cloud File Storage', 'SiOracle', 'File', true, true, true, true, true),
	(211, 'Oracle Cloud Object Storage (S3 Compatibility API)', 'SiOracle', 'File', true, true, true, true, true),
	(212, 'Oracle Database', 'SiOracle', 'Database', true, true, true, true, true),
	(213, 'Oracle Fusion Cloud ERP', 'SiOracle', 'API', true, false, true, true, false),
	(214, 'Oracle GoldenGate', 'SiOracle', 'Stream', true, false, true, true, true),
	(215, 'OVHcloud File Storage', 'FaServer', 'File', true, true, true, true, true),
	(216, 'OVHcloud Object Storage (S3 API)', 'SiAmazons3', 'File', true, true, true, true, true),
	(217, 'PagerDuty', 'FaServer', 'API', true, false, true, true, false),
	(218, 'PayPal', 'FaServer', 'API', true, false, true, true, false),
	(219, 'Pinterest Ads', 'FaServer', 'API', true, false, true, true, false),
	(220, 'Pipedrive', 'FaServer', 'API', true, false, true, true, false),
	(221, 'Plaid', 'FaServer', 'API', true, false, true, true, false),
	(222, 'PostgreSQL Logical Decoding', 'SiPostgresql', 'Stream', true, false, true, true, true),
	(223, 'PrestoDB', 'FaServer', 'Database', true, true, true, true, true),
	(224, 'PubNub', 'FaServer', 'Stream', true, false, true, true, true),
	(225, 'Pusher Channels', 'FaServer', 'Stream', true, false, true, true, true),
	(226, 'QuestDB', 'FaServer', 'Database', true, true, true, true, true),
	(227, 'QuickBooks Online', 'FaServer', 'API', true, false, true, true, false),
	(228, 'RabbitMQ', 'FaServer', 'Stream', true, false, true, true, true),
	(229, 'Reddit', 'FaServer', 'API', true, false, true, true, false),
	(230, 'Redis Streams', 'SiRedis', 'Stream', true, false, true, true, true),
	(231, 'Redpanda', 'FaStream', 'Stream', true, false, true, true, true),
	(232, 'Sage Intacct', 'FaServer', 'API', true, false, true, true, false),
	(233, 'SAP ASE (Sybase)', 'FaServer', 'Database', true, true, true, true, true),
	(234, 'SAP HANA', 'FaServer', 'Database', true, true, true, true, true),
	(235, 'SAP IQ (SQL Anywhere)', 'FaServer', 'Database', true, true, true, true, true),
	(236, 'SAP S/4HANA', 'FaServer', 'API', true, false, true, true, false),
	(237, 'SAP SuccessFactors', 'FaServer', 'API', true, false, true, true, false),
	(238, 'Scaleway Object Storage', 'FaServer', 'File', true, true, true, true, true),
	(239, 'Seagate Lyve Cloud', 'FaServer', 'File', true, true, true, true, true),
	(240, 'Segment', 'FaServer', 'API', true, false, true, true, false),
	(241, 'SendGrid', 'FaServer', 'API', true, false, true, true, false),
	(242, 'Sentry', 'FaServer', 'API', true, false, true, true, false),
	(243, 'Server-Sent Events (SSE)', 'FaServer', 'Stream', true, false, true, true, true),
	(244, 'ServiceNow', 'FaServer', 'API', true, false, true, true, false),
	(245, 'SharePoint Online (Document Libraries)', 'FaServer', 'File', true, false, true, true, true),
	(246, 'Shippo', 'FaServer', 'API', true, false, true, true, false),
	(247, 'Shopify', 'FaServer', 'API', true, false, true, true, false),
	(248, 'SingleStore (MemSQL)', 'FaServer', 'Database', true, true, true, true, true),
	(249, 'Slack', 'FaServer', 'API', true, false, true, true, false),
	(250, 'Smartsheet', 'FaServer', 'API', true, false, true, true, false),
	(251, 'Snapchat Marketing API', 'FaServer', 'API', true, false, true, true, false),
	(252, 'Snowflake Snowpipe Streaming', 'SiSnowflake', 'Stream', true, false, true, true, true),
	(253, 'Socket.IO (self/hosted)', 'FaServer', 'Stream', true, false, true, true, true),
	(254, 'Solace PubSub+', 'FaServer', 'Stream', true, false, true, true, true),
	(255, 'Splunk', 'FaServer', 'API', true, false, true, true, false),
	(256, 'SQL Server CDC/CT', 'FaStream', 'Stream', true, false, true, true, true),
	(259, 'Statuspage', 'FaServer', 'API', true, false, true, true, false),
	(260, 'Storj', 'FaServer', 'File', true, true, true, true, true),
	(261, 'Stripe', 'FaServer', 'API', true, false, true, true, false),
	(262, 'SugarCRM', 'FaServer', 'API', true, false, true, true, false),
	(263, 'Tableau Cloud/Server', 'FaServer', 'API', true, false, true, true, false),
	(264, 'Telegram Bot API', 'FaServer', 'API', true, false, true, true, false),
	(265, 'Tencent Cloud CFS (Cloud File Storage)', 'SiTencentcloud', 'File', true, true, true, true, true),
	(266, 'Tencent Cloud CKafka', 'SiTencentcloud', 'Stream', true, false, true, true, true),
	(267, 'Tencent Cloud Object Storage (COS)', 'SiTencentcloud', 'File', true, true, true, true, true),
	(268, 'Teradata', 'FaServer', 'Database', true, true, true, true, true),
	(269, 'Terraform Cloud', 'FaServer', 'API', true, false, true, true, false),
	(270, 'TIBCO EMS', 'FaServer', 'Stream', true, false, true, true, true),
	(271, 'TiDB', 'FaServer', 'Database', true, true, true, true, true),
	(272, 'TikTok Marketing API', 'FaServer', 'API', true, false, true, true, false),
	(273, 'TimescaleDB', 'FaServer', 'Database', true, true, true, true, true),
	(274, 'Trello', 'FaServer', 'API', true, false, true, true, false),
	(275, 'Trino (PrestoSQL)', 'FaServer', 'Database', true, true, true, true, true),
	(276, 'Twilio', 'FaServer', 'API', true, false, true, true, false),
	(277, 'Twitter/X', 'FaServer', 'API', true, false, true, true, false),
	(278, 'UKG (Kronos)', 'FaServer', 'API', true, false, true, true, false),
	(279, 'UpCloud Object Storage', 'FaServer', 'File', true, true, true, true, true),
	(280, 'UPS', 'FaServer', 'API', true, false, true, true, false),
	(281, 'USPS Web Tools', 'FaServer', 'API', true, false, true, true, false),
	(282, 'Vercel', 'FaServer', 'API', true, false, true, true, false),
	(283, 'Vertica (OpenText)', 'FaServer', 'Database', true, true, true, true, true),
	(284, 'Vitess', 'FaServer', 'Database', true, true, true, true, true),
	(285, 'VoltDB', 'FaServer', 'Database', true, true, true, true, true),
	(286, 'Vultr Object Storage', 'FaServer', 'File', true, true, true, true, true),
	(287, 'WarpStream', 'FaStream', 'Stream', true, false, true, true, true),
	(288, 'Wasabi Hot Cloud Storage', 'FaServer', 'File', true, true, true, true, true),
	(289, 'Webhooks (generic)', 'FaDatabase', 'Stream', true, false, true, true, true),
	(290, 'WebSocket (generic)', 'FaDatabase', 'Stream', true, false, true, true, true),
	(291, 'WooCommerce', 'FaServer', 'API', true, false, true, true, false),
	(292, 'Workday', 'FaServer', 'API', true, false, true, true, false),
	(293, 'Xero', 'FaServer', 'API', true, false, true, true, false),
	(294, 'Yandex Object Storage', 'FaServer', 'File', true, true, true, true, true),
	(295, 'Yodlee', 'FaServer', 'API', true, false, true, true, false),
	(296, 'YouTube Data API', 'FaServer', 'API', true, false, true, true, false),
	(297, 'YugabyteDB (YSQL)', 'FaServer', 'Database', true, true, true, true, true),
	(298, 'Zendesk', 'FaServer', 'API', true, false, true, true, false),
	(299, 'ZeroMQ', 'FaServer', 'Stream', true, false, true, true, true),
	(300, 'Zoho CRM', 'FaServer', 'API', true, false, true, true, false),
	(301, 'Zoho WorkDrive', 'FaServer', 'File', true, false, true, true, true),
	(302, 'Zoom', 'FaServer', 'API', true, false, true, true, false),
	(258, 'Square', 'FaServer', 'API', true, false, true, true, false),
	(257, 'SQLite', 'SiSqlite', 'Database', true, true, false, true, true);


--
-- Data for Name: code_template; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.code_template (id, name, code, created_by_id, created_date, last_updated_by_id, last_updated_date, required_fields) VALUES
	(8, 'Running Jobs', 'import { ServiceDataStoreGrid } from "src/serviceDataStore/ServiceDataStoreGrid";
import type { ServiceDataStoreDefinition, ServiceDataRow } from "src/serviceDataStore/types";

const definition: ServiceDataStoreDefinition<ServiceDataRow> = {
  name: "Running Jobs",
  key: ["id"],
  services: { retrieve: { type: "%%SEARCH_QUERY%%", channel: "query" } },
  columns: %%COLUMNS%%,
};

export default function %%FEATURE_NAME%%() {
  return (
    <ServiceDataStoreGrid
      definition={definition}
      retrieveParams={{ environment: "%%ENVIRONMENT%%" }}
    />
  );
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-08-21 08:55:01.003', NULL, NULL, '{FEATURE_NAME,SEARCH_QUERY,COLUMNS,ENVIRONMENT}'),
	(9, 'Mail Maintenace', 'import { ServiceDataStoreGrid } from "src/serviceDataStore/ServiceDataStoreGrid";
import type { ServiceDataStoreDefinition, ServiceDataRow } from "src/serviceDataStore/types";

const definition: ServiceDataStoreDefinition<ServiceDataRow> = {
  name: "Mail Maintenance",
  key: ["id"],
  services: {
    retrieve: { type: "%%SEARCH_QUERY%%", channel: "query" },
    create: { type: "%%CREATE_EVENT%%", channel: "event" },
    update: { type: "%%UPDATE_EVENT%%", channel: "event" },
    delete: { type: "%%DELETE_EVENT%%", channel: "event" },
  },
  columns: %%COLUMNS%%,
};

export default function %%FEATURE_NAME%%() {
  return <ServiceDataStoreGrid definition={definition} />;
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-12-18 17:47:07.396', NULL, NULL, '{FEATURE_NAME,SEARCH_QUERY,CREATE_EVENT,UPDATE_EVENT,DELETE_EVENT,COLUMNS}'),
	(10, 'Full Image with ChatBox', 'import { useCallback, useEffect, useState } from "react";
import ChatBox from "src/components/ChatBox";
import { useProxy } from "valtio/utils";
import { store } from "src/stores/store";
import useBackend from "src/hooks/useBackend";
import {
	adminEventType,
	adminQueryType,
} from "src/applications/admin/requestsConfig";

const thisApp = "%%APP_NAME%%";
const thisFeature = "%%FEATURE_NAME%%";
const coreApp = "service-core";

export default function %%FEATURE_NAME%%() {
	const { sendQuery, sendEvent } = useBackend();
	const userStore = useProxy(store);

	const [open, setOpen] = useState(false);
	const [busy, setBusy] = useState(false);
	const [text, setText] = useState("");
	const [messages, setMessages] = useState([]);

	const refresh = useCallback(async () => {
		setBusy(true);
		const response = await sendQuery(
			{
				queryType: adminQueryType.GetChatLogs,
				params: {
					application_name: thisApp,
					feature_name: thisFeature,
				},
			},
			coreApp
		);

		setMessages(response.records);
		setBusy(false);
	}, [sendQuery]);

	useEffect(() => {
		refresh();
	}, [refresh]);

	const sendMessage = (msg) => {
		setText("");

		msg = msg.trim();
		if (msg.length > 0) {
			const id = messages.length;

			messages.push({
				by: userStore.user.name,
				message: msg,
				date: new Date().getTime(),
				sent: false,
			});

			setMessages([...messages]);
			sendEvent(
				{
					eventType: adminEventType.CreateChatLog,
					params: {
						application_name: thisApp,
						feature_name: thisFeature,
						message: msg,
					},
				},
				coreApp
			).then((res) => {
				messages[id].date = new Date(res.date).getTime();
				messages[id].sent = true;
				setMessages([...messages]);
			});
		}
	};

	return (
		<>
			<img className="w-full h-screen" src={"%%IMG_SRC%%"} />
			<div className="fixed bottom-0 right-0">
				<ChatBox
					open={open}
					busy={busy}
					onOpen={() => setOpen(!open)}
					onRefresh={refresh}
					titleText={open ? "Conversation" : "Join the Conversation…"}
					messages={messages}
					inputText={text}
					onInputTextChange={(val) => setText(val)}
					onMessageSend={sendMessage}
				/>
			</div>
		</>
	);
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-08-21 08:56:18.387', NULL, NULL, NULL),
	(1, 'SelectBox', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(11, 'Simple HTML Page', 'import { Suspense } from "react";
import DOMPurify from "dompurify";

const SanitizedContent = ({ html }: { html: string }) => {
  const sanitizedData = () => ({
    __html: DOMPurify.sanitize(html),
  });

  return <div dangerouslySetInnerHTML={sanitizedData()} />;
};

export default function %%FEATURE_NAME%%() {
  const content = `%%HTML%%`; // Large HTML content here

  return (
    <div className="w-full h-full">
      <Suspense fallback={<div>Loading content...</div>}>
        <SanitizedContent html={content} />
      </Suspense>
    </div>
  );
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-11-29 16:41:12.475', NULL, NULL, '{FEATURE_NAME,HTML}'),
	(4, 'ApplicationSelectBox', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(5, 'PerchEnvironmentSelectBox', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(6, 'PerchGlobalFilters', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(3, 'GridButton', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(7, 'DataGrid AppBar Feature', 'import { ServiceDataStoreGrid } from "src/serviceDataStore/ServiceDataStoreGrid";
import type { ServiceDataStoreDefinition, ServiceDataRow } from "src/serviceDataStore/types";

const definition: ServiceDataStoreDefinition<ServiceDataRow> = {
  name: "%%FEATURE_NAME%%",
  key: ["id"],
  services: { retrieve: { type: "%%SEARCH_QUERY%%", channel: "query" } },
  columns: %%COLUMNS%%,
};

export default function %%FEATURE_NAME%%() {
  return <ServiceDataStoreGrid definition={definition} />;
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-08-03 15:58:01.878', NULL, NULL, '{APP_NAME,SEARCH_QUERY,COLUMNS,FEATURE_NAME}'),
	(13, 'Switch', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(14, 'NotificationDropdown', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(15, 'Logo', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(16, 'UserDropdown', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(18, 'DevModeSwitch', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024', NULL),
	(19, 'Test Page', 'export default function %%ZONE_OBJECT_NAME%%() {
	return (
		<div className="w-full h-full">
			This is auto generated code
		</div>
	);
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-11-29 16:41:12.475', NULL, NULL, NULL),
	(20, 'SubMenu', '', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(12, 'Editable DataGrid with Toolbar', 'import { ServiceDataStoreGrid } from "src/serviceDataStore/ServiceDataStoreGrid";
import type { ServiceDataStoreDefinition, ServiceDataRow } from "src/serviceDataStore/types";

const definition: ServiceDataStoreDefinition<ServiceDataRow> = {
  name: "%%FEATURE_NAME%%",
  key: ["id"],
  services: {
    retrieve: { type: "%%SEARCH_QUERY%%", channel: "query" },
    create: { type: "%%CREATE_EVENT%%", channel: "event" },
    update: { type: "%%UPDATE_EVENT%%", channel: "event" },
    delete: { type: "%%DELETE_EVENT%%", channel: "event" },
  },
  columns: %%COLUMNS%%,
};

export default function %%FEATURE_NAME%%() {
  return <ServiceDataStoreGrid definition={definition} />;
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-08-21 08:57:16.885', NULL, NULL, '{APP_NAME,SEARCH_QUERY,CREATE_EVENT,UPDATE_EVENT,DELETE_EVENT,COLUMNS,FEATURE_NAME}'),
	(21, 'PipelineGroupSelectBox', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(22, 'ProjectSelectBox', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(23, 'ChatBotTabItem', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(24, 'ViewSearchParamsButton', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(25, 'PipelineSelectBox', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL),
	(26, 'Separator', NULL, 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', 'ef4bf92e-b9d8-4a2d-a0fa-9e92cd137e6a', '2023-12-15 13:53:43.024551', NULL);


--
-- Data for Name: console; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.console (id, application_key, console_key, console_name, slug, base_path, default_route_path, layout_config, is_default, created_at, updated_at, is_active_row) VALUES
	('f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'everyarrow-platform', 'everyarrow-platform-console', 'EveryArrow Platform Console', 'platform', '/platform', '/pipelines', '{"hasNav1": true, "hasNav2": true, "hasFooter": false, "hasToolbar": true}', true, '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true);


--
-- Data for Name: console_route; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.console_route (id, console_id, route_key, route_path, component_key, page_title, capability_key, is_default, metadata, created_at, updated_at, is_active_row) VALUES
	('170cb7c3-e5ad-44b3-abc6-55b433b74c9c', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.dittoe.dashboard', '/dittoe/dashboard', 'dittoe.dashboard', 'DITTOE Dashboard', 'everyarrow-platform.nav.dittoe.dashboard', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('32c5096f-45ca-4f7f-9cc9-39dd836c95f4', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.dittoe.pipelines', '/dittoe/pipelines', 'dittoe.pipelines', 'Pipelines', 'everyarrow-platform.nav.dittoe.pipelines', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('52e734b5-da3b-4704-8a5b-f9ef658f35c5', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.dittoe.orchestrations', '/dittoe/orchestrations', 'dittoe.orchestrations', 'Orchestrations', 'everyarrow-platform.nav.dittoe.orchestrations', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('aa6012dd-d14d-44b2-82aa-adcaccfeba87', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.dittoe.connections', '/dittoe/connections', 'dittoe.connections', 'Connections', 'everyarrow-platform.nav.dittoe.connections', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c01cc31d-db9a-47cd-8c86-4b21b626bbea', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.foundry.plugins', '/foundry/plugins', 'foundry.plugins', 'Plugins', 'everyarrow-platform.nav.foundry.plugins', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('a67b9626-5826-4d00-bd2a-4d3febb03b72', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.foundry.functions', '/foundry/functions', 'foundry.functions', 'Functions', 'everyarrow-platform.nav.foundry.functions', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('39c784a7-35ed-4eb4-979f-b310314b8ab9', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.perch.dashboard', '/perch/dashboard', 'perch.dashboard', 'Perch Dashboard', 'everyarrow-platform.nav.perch.dashboard', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('bc0d6f60-3e0d-4e87-b673-c50960bb2b59', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.perch.reports', '/perch/reports', 'perch.reports', 'Reports', 'everyarrow-platform.nav.perch.reports', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('f3059f79-41ba-4b7c-b398-9c142149eea8', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.perch.logs', '/perch/logs', 'perch.logs', 'Logs', 'everyarrow-platform.nav.perch.logs', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('70e744b1-b496-48bc-be34-5789a86062ae', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.security.applications', '/security/applications', 'security.applications', 'Applications', 'everyarrow-platform.nav.security.applications', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('6926e16c-1358-47b1-8740-6b104df1f585', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.security.users', '/security/users', 'security.users', 'Users', 'everyarrow-platform.nav.security.users', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('a71e945b-992b-4938-b586-8d72e81f8fe2', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.security.roles', '/security/roles', 'security.roles', 'Roles', 'everyarrow-platform.nav.security.roles', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('eb5d9a61-0beb-497d-b3ce-6aa6dc7f8895', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.security.api-keys', '/security/api-keys', 'security.api-keys', 'API Keys', 'everyarrow-platform.nav.security.api-keys', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('29177673-a628-4cf0-b6e8-16f8568d4697', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.model.models', '/model/models', 'model.models', 'Models', 'everyarrow-platform.nav.model.models', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('3400d0d0-4abb-42ca-9680-fe398232317c', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.model.prompts', '/model/prompts', 'model.prompts', 'Prompts', 'everyarrow-platform.nav.model.prompts', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('abc8a451-4abd-4575-b959-625fc8c7bcd8', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'route.model.evaluations', '/model/evaluations', 'model.evaluations', 'Evaluations', 'everyarrow-platform.nav.model.evaluations', false, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true);


--
-- Data for Name: console_zone; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.console_zone (id, console_id, zone_key, zone_kind, zone_name, display_order, is_required, created_at, updated_at, is_active_row) VALUES
	('1f4ad9fe-47ef-450a-8892-cf634852eb01', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'nav.level1', 'NAV_LEVEL_1', 'Primary Navigation', 10, true, '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'nav.level2', 'NAV_LEVEL_2', 'Secondary Navigation', 20, true, '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('8973a0ea-9415-47e3-a05f-d436665d8347', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'toolbar.context', 'TOOLBAR', 'Context Toolbar', 30, true, '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('cb6a5a79-593e-4403-b779-46f86fe4c9e9', 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8', 'content.main', 'CONTENT', 'Main Content', 40, true, '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true);


--
-- Data for Name: ea_application; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.ea_application (id, application_key, display_name, description, default_console_key, created_at, updated_at, is_active_row) VALUES
	('d3bc448e-5147-45c8-8388-552b43b74e71', 'everyarrow-platform', 'EveryArrow Platform', 'Unified non-marketing EveryArrow application surface.', 'everyarrow-platform-console', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true);


--
-- Data for Name: wizard; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.wizard (id, config, created_by_id, created_date, last_updated_by_id, last_updated_date, template_id) VALUES
	(4, '{
	"templateType": "DataGrid AppBar Feature",
	"wizardPages": [
		{
			"config": { "items": ["EQB", "TAP", "Perch"] },
			"displayName": "Enter application name",
			"codeName": "app_name",
			"description": "Enter app name in content page",
			"wizardPageType": "SelectBox"
		},
		{
			"config": {},
			"displayName": "Enter query type",
			"codeName": "load",
			"description": "Enter query type",
			"wizardPageType": "TextBox"
		},
		{
			"config": {},
			"displayName": "Enter columns",
			"codeName": "columns",
			"description": "Enter columns retrieved from query",
			"wizardPageType": "QueryDataGrid"
		}
	]
}
', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', '2023-08-04 10:06:55.910496', NULL, NULL, 7);


--
-- Data for Name: zone_item; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.zone_item (id, console_zone_id, parent_zone_item_id, route_id, zone_item_key, item_kind, display_name, description, capability_key, icon_key, component_key, signal_key, align, display_order, is_auth_protected, onboarding_required, layout_override, metadata, created_at, updated_at, is_active_row) VALUES
	('9ecd8bbf-32dd-4545-b97f-93790f56f384', '1f4ad9fe-47ef-450a-8892-cf634852eb01', NULL, NULL, 'module.model', 'MODULE', 'MODEL', NULL, 'everyarrow-platform.module.model', 'LuBrain', NULL, NULL, NULL, 50, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('7893db79-499d-48f9-8393-8a0f7d3b49c7', '1f4ad9fe-47ef-450a-8892-cf634852eb01', NULL, NULL, 'module.security', 'MODULE', 'SECURITY', NULL, 'everyarrow-platform.module.security', 'LuShield', NULL, NULL, NULL, 40, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('f63e734c-d9b2-4f5f-93ac-88bc9584ba49', '1f4ad9fe-47ef-450a-8892-cf634852eb01', NULL, NULL, 'module.perch', 'MODULE', 'PERCH', NULL, 'everyarrow-platform.module.perch', 'LuActivity', NULL, NULL, NULL, 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('90436258-d3b9-49a8-9346-dc27d5d5a7be', '1f4ad9fe-47ef-450a-8892-cf634852eb01', NULL, NULL, 'module.foundry', 'MODULE', 'FOUNDRY', NULL, 'everyarrow-platform.module.foundry', 'LuFactory', NULL, NULL, NULL, 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('9665a0c5-c7ae-4a00-b452-374f8d4cca13', '1f4ad9fe-47ef-450a-8892-cf634852eb01', NULL, NULL, 'module.dittoe', 'MODULE', 'DITTOE', NULL, 'everyarrow-platform.module.dittoe', 'LuWorkflow', NULL, NULL, NULL, 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('01e59a02-dda4-4d58-948d-6a0a9db9b7f3', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '9665a0c5-c7ae-4a00-b452-374f8d4cca13', '170cb7c3-e5ad-44b3-abc6-55b433b74c9c', 'nav2.dittoe.dashboard', 'ROUTE', 'Dashboard', NULL, 'everyarrow-platform.nav.dittoe.dashboard', 'LuGauge', NULL, NULL, NULL, 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('6f6cd45c-6f65-4ff5-97fe-c643d379b76d', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '9665a0c5-c7ae-4a00-b452-374f8d4cca13', '32c5096f-45ca-4f7f-9cc9-39dd836c95f4', 'nav2.dittoe.pipelines', 'ROUTE', 'Pipelines', NULL, 'everyarrow-platform.nav.dittoe.pipelines', 'LuGitBranch', NULL, NULL, NULL, 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('abe7cafa-cecd-4c8c-96dc-afb7151d0acf', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '9665a0c5-c7ae-4a00-b452-374f8d4cca13', '52e734b5-da3b-4704-8a5b-f9ef658f35c5', 'nav2.dittoe.orchestrations', 'ROUTE', 'Orchestrations', NULL, 'everyarrow-platform.nav.dittoe.orchestrations', 'LuNetwork', NULL, NULL, NULL, 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '9665a0c5-c7ae-4a00-b452-374f8d4cca13', 'aa6012dd-d14d-44b2-82aa-adcaccfeba87', 'nav2.dittoe.connections', 'ROUTE', 'Connections', NULL, 'everyarrow-platform.nav.dittoe.connections', 'LuCable', NULL, NULL, NULL, 40, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('88b3295b-5cb6-48a7-b4df-8efb1e5b5068', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '90436258-d3b9-49a8-9346-dc27d5d5a7be', 'c01cc31d-db9a-47cd-8c86-4b21b626bbea', 'nav2.foundry.plugins', 'ROUTE', 'Plugins', NULL, 'everyarrow-platform.nav.foundry.plugins', 'LuPackage', NULL, NULL, NULL, 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('5a1af482-8861-4603-9fdc-ee0fd55787fd', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '90436258-d3b9-49a8-9346-dc27d5d5a7be', 'a67b9626-5826-4d00-bd2a-4d3febb03b72', 'nav2.foundry.functions', 'ROUTE', 'Functions', NULL, 'everyarrow-platform.nav.foundry.functions', 'LuFunctionSquare', NULL, NULL, NULL, 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('96ff5f9b-83c0-4211-9777-d9069f230e78', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '9ecd8bbf-32dd-4545-b97f-93790f56f384', '29177673-a628-4cf0-b6e8-16f8568d4697', 'nav2.model.models', 'ROUTE', 'Models', NULL, 'everyarrow-platform.nav.model.models', 'LuBoxes', NULL, NULL, NULL, 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('089e5968-ab87-419b-af17-44d2f3c9654d', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '9ecd8bbf-32dd-4545-b97f-93790f56f384', '3400d0d0-4abb-42ca-9680-fe398232317c', 'nav2.model.prompts', 'ROUTE', 'Prompts', NULL, 'everyarrow-platform.nav.model.prompts', 'LuMessageSquareText', NULL, NULL, NULL, 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('4efa983f-4ef8-4618-bdda-3bbe1d9652ab', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '9ecd8bbf-32dd-4545-b97f-93790f56f384', 'abc8a451-4abd-4575-b959-625fc8c7bcd8', 'nav2.model.evaluations', 'ROUTE', 'Evaluations', NULL, 'everyarrow-platform.nav.model.evaluations', 'LuClipboardCheck', NULL, NULL, NULL, 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('9d675264-24e6-4662-876c-a6f8ae717369', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', 'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', '39c784a7-35ed-4eb4-979f-b310314b8ab9', 'nav2.perch.dashboard', 'ROUTE', 'Dashboard', NULL, 'everyarrow-platform.nav.perch.dashboard', 'LuGauge', NULL, NULL, NULL, 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('e40fe748-c68a-4e49-8d20-875c1ff8d726', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', 'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', 'bc0d6f60-3e0d-4e87-b673-c50960bb2b59', 'nav2.perch.reports', 'ROUTE', 'Reports', NULL, 'everyarrow-platform.nav.perch.reports', 'LuBarChart3', NULL, NULL, NULL, 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('9ea53cd9-b580-4c83-a0ce-4e2eba706c16', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', 'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', 'f3059f79-41ba-4b7c-b398-9c142149eea8', 'nav2.perch.logs', 'ROUTE', 'Logs', NULL, 'everyarrow-platform.nav.perch.logs', 'LuList', NULL, NULL, NULL, 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('0664041e-fde3-4186-89d8-8c87a1ea7aab', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '7893db79-499d-48f9-8393-8a0f7d3b49c7', '70e744b1-b496-48bc-be34-5789a86062ae', 'nav2.security.applications', 'ROUTE', 'Applications', NULL, 'everyarrow-platform.nav.security.applications', 'LuAppWindow', NULL, NULL, NULL, 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c4ec6e24-7166-454e-8cf6-4f94f5f416bd', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '7893db79-499d-48f9-8393-8a0f7d3b49c7', '6926e16c-1358-47b1-8740-6b104df1f585', 'nav2.security.users', 'ROUTE', 'Users', NULL, 'everyarrow-platform.nav.security.users', 'LuUsers', NULL, NULL, NULL, 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('48153477-c320-4439-bcbd-762494eb2a95', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '7893db79-499d-48f9-8393-8a0f7d3b49c7', 'a71e945b-992b-4938-b586-8d72e81f8fe2', 'nav2.security.roles', 'ROUTE', 'Roles', NULL, 'everyarrow-platform.nav.security.roles', 'LuBadgeCheck', NULL, NULL, NULL, 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('ee7a4006-e5c8-419b-b45f-d8837e574ef6', 'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1', '7893db79-499d-48f9-8393-8a0f7d3b49c7', 'eb5d9a61-0beb-497d-b3ce-6aa6dc7f8895', 'nav2.security.api-keys', 'ROUTE', 'API Keys', NULL, 'everyarrow-platform.nav.security.api-keys', 'LuKeyRound', NULL, NULL, NULL, 40, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('05850e62-5ba9-4622-bd19-f7299d015d43', '8973a0ea-9415-47e3-a05f-d436665d8347', '6f6cd45c-6f65-4ff5-97fe-c643d379b76d', NULL, 'toolbar.dittoe.pipelines.start', 'TOOLBAR_ACTION', 'Start', NULL, 'everyarrow-platform.toolbar.dittoe.pipelines.start', 'LuPlay', 'grid-button', 'onPipelineStartButtonClick', 'LEFT', 50, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('b24f5043-9f23-41b3-8f56-b62b75c2008d', '8973a0ea-9415-47e3-a05f-d436665d8347', '6f6cd45c-6f65-4ff5-97fe-c643d379b76d', NULL, 'toolbar.dittoe.pipelines.preview', 'TOOLBAR_ACTION', 'Preview', NULL, 'everyarrow-platform.toolbar.dittoe.pipelines.preview', 'LuEye', 'grid-button', 'onPipelinePreviewButtonClick', 'LEFT', 40, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('0d7be80b-99ce-4cee-ba8c-77b52242693b', '8973a0ea-9415-47e3-a05f-d436665d8347', '6f6cd45c-6f65-4ff5-97fe-c643d379b76d', NULL, 'toolbar.dittoe.pipelines.delete', 'TOOLBAR_ACTION', 'Delete', NULL, 'everyarrow-platform.toolbar.dittoe.pipelines.delete', 'LuTrash2', 'grid-button', 'onPipelineDeleteButtonClick', 'LEFT', 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('26e3c81e-d652-4456-af25-035c70c2b7ec', '8973a0ea-9415-47e3-a05f-d436665d8347', '6f6cd45c-6f65-4ff5-97fe-c643d379b76d', NULL, 'toolbar.dittoe.pipelines.edit', 'TOOLBAR_ACTION', 'Edit', NULL, 'everyarrow-platform.toolbar.dittoe.pipelines.edit', 'LuPencil', 'grid-button', 'onPipelineEditButtonClick', 'LEFT', 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('8dae20d5-9d09-4ec8-9999-bca2ca292664', '8973a0ea-9415-47e3-a05f-d436665d8347', '6f6cd45c-6f65-4ff5-97fe-c643d379b76d', NULL, 'toolbar.dittoe.pipelines.new', 'TOOLBAR_ACTION', 'New', NULL, 'everyarrow-platform.toolbar.dittoe.pipelines.new', 'LuPlus', 'grid-button', 'onPipelineNewButtonClick', 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('b3f88525-88a9-43c0-ae16-f6dbf1a693fe', '8973a0ea-9415-47e3-a05f-d436665d8347', 'abe7cafa-cecd-4c8c-96dc-afb7151d0acf', NULL, 'toolbar.dittoe.orchestrations.delete', 'TOOLBAR_ACTION', 'Delete', NULL, 'everyarrow-platform.toolbar.dittoe.orchestrations.delete', 'LuTrash2', 'grid-button', 'onOrchestrationDeleteButtonClick', 'LEFT', 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('920707ad-90de-4fde-a6ee-384173aee66c', '8973a0ea-9415-47e3-a05f-d436665d8347', 'abe7cafa-cecd-4c8c-96dc-afb7151d0acf', NULL, 'toolbar.dittoe.orchestrations.schedule', 'TOOLBAR_ACTION', 'Schedule', NULL, 'everyarrow-platform.toolbar.dittoe.orchestrations.schedule', 'LuCalendarClock', 'grid-button', 'onOrchestrationScheduleButtonClick', 'LEFT', 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('371c9c1e-0357-4152-a94a-2aad856ae3e2', '8973a0ea-9415-47e3-a05f-d436665d8347', 'abe7cafa-cecd-4c8c-96dc-afb7151d0acf', NULL, 'toolbar.dittoe.orchestrations.start', 'TOOLBAR_ACTION', 'Start', NULL, 'everyarrow-platform.toolbar.dittoe.orchestrations.start', 'LuPlay', 'grid-button', 'onOrchestrationStartButtonClick', 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('3fb3822e-6202-48b1-8c15-63361d9c0b1b', '8973a0ea-9415-47e3-a05f-d436665d8347', '17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc', NULL, 'toolbar.dittoe.connections.test', 'TOOLBAR_ACTION', 'Test', NULL, 'everyarrow-platform.toolbar.dittoe.connections.test', 'LuPlugZap', 'grid-button', 'onConnectionsTest', 'LEFT', 40, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('d08f111f-16c6-4138-a865-08c5649df628', '8973a0ea-9415-47e3-a05f-d436665d8347', '17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc', NULL, 'toolbar.dittoe.connections.delete', 'TOOLBAR_ACTION', 'Delete', NULL, 'everyarrow-platform.toolbar.dittoe.connections.delete', 'LuTrash2', 'grid-button', 'onConnectionsGridDelete', 'LEFT', 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('68164483-60a7-4fa1-a746-23524afa3c35', '8973a0ea-9415-47e3-a05f-d436665d8347', '17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc', NULL, 'toolbar.dittoe.connections.edit', 'TOOLBAR_ACTION', 'Edit', NULL, 'everyarrow-platform.toolbar.dittoe.connections.edit', 'LuPencil', 'grid-button', 'onConnectionsGridEdit', 'LEFT', 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('a7a459eb-a89d-4c41-aa9b-baaabd7cc726', '8973a0ea-9415-47e3-a05f-d436665d8347', '17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc', NULL, 'toolbar.dittoe.connections.new', 'TOOLBAR_ACTION', 'New', NULL, 'everyarrow-platform.toolbar.dittoe.connections.new', 'LuPlus', 'grid-button', 'onConnectionsGridAdd', 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c35b28f1-9858-47cd-87b1-2d5179763954', '8973a0ea-9415-47e3-a05f-d436665d8347', '96ff5f9b-83c0-4211-9777-d9069f230e78', NULL, 'toolbar.model.models.delete', 'TOOLBAR_ACTION', 'Delete', NULL, 'everyarrow-platform.toolbar.model.models.delete', 'LuTrash2', 'grid-button', 'onModelsGridDelete', 'LEFT', 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('f6f07661-108f-4f99-8acc-c733024f396b', '8973a0ea-9415-47e3-a05f-d436665d8347', '96ff5f9b-83c0-4211-9777-d9069f230e78', NULL, 'toolbar.model.models.edit', 'TOOLBAR_ACTION', 'Edit', NULL, 'everyarrow-platform.toolbar.model.models.edit', 'LuPencil', 'grid-button', 'onModelsGridEdit', 'LEFT', 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('76840fe9-96ce-4c50-bc7a-04f48d25a0b1', '8973a0ea-9415-47e3-a05f-d436665d8347', '96ff5f9b-83c0-4211-9777-d9069f230e78', NULL, 'toolbar.model.models.new', 'TOOLBAR_ACTION', 'New', NULL, 'everyarrow-platform.toolbar.model.models.new', 'LuPlus', 'grid-button', 'onModelsGridAdd', 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c97f3cc0-4446-43f1-819e-95a71977f690', '8973a0ea-9415-47e3-a05f-d436665d8347', 'c4ec6e24-7166-454e-8cf6-4f94f5f416bd', NULL, 'toolbar.security.users.delete', 'TOOLBAR_ACTION', 'Delete', NULL, 'everyarrow-platform.toolbar.security.users.delete', 'LuTrash2', 'grid-button', 'onUsersGridDelete', 'LEFT', 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('07dd1a77-f90e-4ebe-ada9-cc8c3ea18154', '8973a0ea-9415-47e3-a05f-d436665d8347', 'c4ec6e24-7166-454e-8cf6-4f94f5f416bd', NULL, 'toolbar.security.users.edit', 'TOOLBAR_ACTION', 'Edit', NULL, 'everyarrow-platform.toolbar.security.users.edit', 'LuPencil', 'grid-button', 'onUsersGridEdit', 'LEFT', 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('04b05a56-3933-4ad2-b2a1-4260a59f3e31', '8973a0ea-9415-47e3-a05f-d436665d8347', 'c4ec6e24-7166-454e-8cf6-4f94f5f416bd', NULL, 'toolbar.security.users.new', 'TOOLBAR_ACTION', 'New', NULL, 'everyarrow-platform.toolbar.security.users.new', 'LuPlus', 'grid-button', 'onUsersGridAdd', 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('e064d86a-2eda-4c92-9f3e-ae61acc635cb', '8973a0ea-9415-47e3-a05f-d436665d8347', '48153477-c320-4439-bcbd-762494eb2a95', NULL, 'toolbar.security.roles.delete', 'TOOLBAR_ACTION', 'Delete', NULL, 'everyarrow-platform.toolbar.security.roles.delete', 'LuTrash2', 'grid-button', 'onRolesGridDelete', 'LEFT', 30, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('eaeeb453-8752-4974-b381-18d54fa3c598', '8973a0ea-9415-47e3-a05f-d436665d8347', '48153477-c320-4439-bcbd-762494eb2a95', NULL, 'toolbar.security.roles.edit', 'TOOLBAR_ACTION', 'Edit', NULL, 'everyarrow-platform.toolbar.security.roles.edit', 'LuPencil', 'grid-button', 'onRolesGridEdit', 'LEFT', 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('dede505f-c4a9-435b-91eb-71783fb608c1', '8973a0ea-9415-47e3-a05f-d436665d8347', '48153477-c320-4439-bcbd-762494eb2a95', NULL, 'toolbar.security.roles.new', 'TOOLBAR_ACTION', 'New', NULL, 'everyarrow-platform.toolbar.security.roles.new', 'LuPlus', 'grid-button', 'onRolesGridAdd', 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c45313a7-ed07-42d1-80bd-199e682306c5', '8973a0ea-9415-47e3-a05f-d436665d8347', 'ee7a4006-e5c8-419b-b45f-d8837e574ef6', NULL, 'toolbar.security.api-keys.delete', 'TOOLBAR_ACTION', 'Delete', NULL, 'everyarrow-platform.toolbar.security.api-keys.delete', 'LuTrash2', 'grid-button', 'onApiKeysDeleteButtonClick', 'LEFT', 20, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('97de8939-21e3-498b-9b4b-f1c1e4601ab9', '8973a0ea-9415-47e3-a05f-d436665d8347', 'ee7a4006-e5c8-419b-b45f-d8837e574ef6', NULL, 'toolbar.security.api-keys.new', 'TOOLBAR_ACTION', 'New', NULL, 'everyarrow-platform.toolbar.security.api-keys.new', 'LuPlus', 'grid-button', 'onApiKeysAddButtonClick', 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('95ceef01-4043-4219-b3b1-38224562fc3e', '8973a0ea-9415-47e3-a05f-d436665d8347', NULL, NULL, 'toolbar.global.user-menu', 'TOOLBAR_COMPONENT', 'User Menu', NULL, 'everyarrow-platform.toolbar.user-menu', 'LuUserCircle', 'user-dropdown', NULL, 'RIGHT', 910, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('b32b42e9-129c-4b30-b2c8-b1eff7f95d0f', '8973a0ea-9415-47e3-a05f-d436665d8347', NULL, NULL, 'toolbar.global.notifications', 'TOOLBAR_COMPONENT', 'Notifications', NULL, 'everyarrow-platform.toolbar.notifications', 'LuBell', 'notification-dropdown', NULL, 'RIGHT', 900, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c113452e-4e70-49fc-973c-3f5707c64464', '8973a0ea-9415-47e3-a05f-d436665d8347', NULL, NULL, 'toolbar.global.application-select', 'TOOLBAR_COMPONENT', 'Application', NULL, 'everyarrow-platform.toolbar.application-select', 'LuAppWindow', 'application-select', NULL, 'LEFT', 10, true, false, '{}', '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true);


--
-- Data for Name: zone_item_capability_requirement; Type: TABLE DATA; Schema: console; Owner: -
--

INSERT INTO console.zone_item_capability_requirement (id, zone_item_id, capability_key, requirement_kind, authorization_effect, is_required, metadata, created_at, updated_at, is_active_row) VALUES
	('53064be6-f29d-4e27-ac6b-5868934e3839', '9665a0c5-c7ae-4a00-b452-374f8d4cca13', 'everyarrow-platform.module.dittoe', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('af6fe08e-165b-4d78-9101-a17e5d737d70', '90436258-d3b9-49a8-9346-dc27d5d5a7be', 'everyarrow-platform.module.foundry', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('8ab6996c-206e-46f5-bf10-63f1fa70e4cf', '9ecd8bbf-32dd-4545-b97f-93790f56f384', 'everyarrow-platform.module.model', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('1a8f4ef6-0f41-407a-8c33-120216ce3131', 'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', 'everyarrow-platform.module.perch', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c8b42ca4-c5a4-4471-b297-35d50ecdad47', '7893db79-499d-48f9-8393-8a0f7d3b49c7', 'everyarrow-platform.module.security', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('174372b4-7581-44d7-9aac-3ac104daf337', '17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc', 'everyarrow-platform.nav.dittoe.connections', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('53f28dfa-44ca-45c8-b546-fcb46d8f0c9e', '01e59a02-dda4-4d58-948d-6a0a9db9b7f3', 'everyarrow-platform.nav.dittoe.dashboard', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('8dba1265-41ce-4cb6-91eb-70c921c0f61e', 'abe7cafa-cecd-4c8c-96dc-afb7151d0acf', 'everyarrow-platform.nav.dittoe.orchestrations', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('e732ca1e-69e1-4e91-9a3f-7bbac0a70c37', '6f6cd45c-6f65-4ff5-97fe-c643d379b76d', 'everyarrow-platform.nav.dittoe.pipelines', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('5c4764d1-2a88-49c0-b7f1-bfbfd93e1e07', '5a1af482-8861-4603-9fdc-ee0fd55787fd', 'everyarrow-platform.nav.foundry.functions', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('e794a664-69db-4c26-8876-13076bd3f707', '88b3295b-5cb6-48a7-b4df-8efb1e5b5068', 'everyarrow-platform.nav.foundry.plugins', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('4705be38-947d-403b-a889-2f280e9c8986', '4efa983f-4ef8-4618-bdda-3bbe1d9652ab', 'everyarrow-platform.nav.model.evaluations', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('6ed0f4a3-e69c-4e6c-943f-2d1f40a6b14a', '96ff5f9b-83c0-4211-9777-d9069f230e78', 'everyarrow-platform.nav.model.models', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('23a9616c-c711-44d0-8cbb-200e8a4c3489', '089e5968-ab87-419b-af17-44d2f3c9654d', 'everyarrow-platform.nav.model.prompts', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('6eeacf98-3e9e-407d-a735-f239695c35d5', '9d675264-24e6-4662-876c-a6f8ae717369', 'everyarrow-platform.nav.perch.dashboard', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('37e61674-9c89-48df-9cc6-29c6d30dc1d4', '9ea53cd9-b580-4c83-a0ce-4e2eba706c16', 'everyarrow-platform.nav.perch.logs', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('68880a91-67b1-4cbe-ae81-f59d7217aebe', 'e40fe748-c68a-4e49-8d20-875c1ff8d726', 'everyarrow-platform.nav.perch.reports', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c494ddca-2f53-480e-a68c-c902a054ac82', 'ee7a4006-e5c8-419b-b45f-d8837e574ef6', 'everyarrow-platform.nav.security.api-keys', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('9df474d7-5fec-423b-b641-dac1764cf46e', '0664041e-fde3-4186-89d8-8c87a1ea7aab', 'everyarrow-platform.nav.security.applications', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('a16c7db4-85dc-4b7e-98fe-432c1235f58d', '48153477-c320-4439-bcbd-762494eb2a95', 'everyarrow-platform.nav.security.roles', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('d5250f67-41be-4aec-afd6-0634352aa2eb', 'c4ec6e24-7166-454e-8cf6-4f94f5f416bd', 'everyarrow-platform.nav.security.users', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('dcb5a8dc-22fe-4ff9-9265-0cfb326e52ff', 'd08f111f-16c6-4138-a865-08c5649df628', 'everyarrow-platform.toolbar.dittoe.connections.delete', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('9943cd8a-316b-45c5-9d2a-3cfe0ab9196b', '68164483-60a7-4fa1-a746-23524afa3c35', 'everyarrow-platform.toolbar.dittoe.connections.edit', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('7de17b12-3811-4c6b-8efe-62e88ee95500', 'a7a459eb-a89d-4c41-aa9b-baaabd7cc726', 'everyarrow-platform.toolbar.dittoe.connections.new', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('be22d408-fdba-4827-9ffb-aaee6c02fc04', '3fb3822e-6202-48b1-8c15-63361d9c0b1b', 'everyarrow-platform.toolbar.dittoe.connections.test', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c966644c-d352-452d-9a1e-4cb12c4a9d09', 'b3f88525-88a9-43c0-ae16-f6dbf1a693fe', 'everyarrow-platform.toolbar.dittoe.orchestrations.delete', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('12e8d576-58ff-49f9-b3bc-a7f70210123c', '920707ad-90de-4fde-a6ee-384173aee66c', 'everyarrow-platform.toolbar.dittoe.orchestrations.schedule', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('acf34f88-83d7-42dd-b51a-4bfeaa9bd1f4', '371c9c1e-0357-4152-a94a-2aad856ae3e2', 'everyarrow-platform.toolbar.dittoe.orchestrations.start', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('0e0bd1ad-3817-4d46-94a0-b6d718dca29f', '0d7be80b-99ce-4cee-ba8c-77b52242693b', 'everyarrow-platform.toolbar.dittoe.pipelines.delete', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('eddc28e4-883b-41ac-a875-a5eeb2c7c9a3', '26e3c81e-d652-4456-af25-035c70c2b7ec', 'everyarrow-platform.toolbar.dittoe.pipelines.edit', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('3f32115a-8ff2-4d10-b012-35cd74303b8c', '8dae20d5-9d09-4ec8-9999-bca2ca292664', 'everyarrow-platform.toolbar.dittoe.pipelines.new', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('6198b781-5b3e-46db-acb1-15695967404e', 'b24f5043-9f23-41b3-8f56-b62b75c2008d', 'everyarrow-platform.toolbar.dittoe.pipelines.preview', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('1fd9ff1c-b5b4-4aec-ae13-2ea57f42a037', '05850e62-5ba9-4622-bd19-f7299d015d43', 'everyarrow-platform.toolbar.dittoe.pipelines.start', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('4f830cdc-6ea9-4dbb-9bad-3e514a9200cf', 'c113452e-4e70-49fc-973c-3f5707c64464', 'everyarrow-platform.toolbar.application-select', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('91131e44-c7c8-4e5e-948e-8243cb6c642e', 'b32b42e9-129c-4b30-b2c8-b1eff7f95d0f', 'everyarrow-platform.toolbar.notifications', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('f7319d06-b98e-4623-85a9-299c97ce57ea', '95ceef01-4043-4219-b3b1-38224562fc3e', 'everyarrow-platform.toolbar.user-menu', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('3ead2a8f-b623-4675-84ae-f7ce7f660251', 'c35b28f1-9858-47cd-87b1-2d5179763954', 'everyarrow-platform.toolbar.model.models.delete', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('160bbbf5-d60f-40b1-8a2d-62c2efa19b6d', 'f6f07661-108f-4f99-8acc-c733024f396b', 'everyarrow-platform.toolbar.model.models.edit', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('879f74bf-42de-4553-b290-49104ac57ec4', '76840fe9-96ce-4c50-bc7a-04f48d25a0b1', 'everyarrow-platform.toolbar.model.models.new', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('77da5546-8888-4040-b395-ebd54c7c5679', 'c45313a7-ed07-42d1-80bd-199e682306c5', 'everyarrow-platform.toolbar.security.api-keys.delete', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('28dc1b0f-ae88-4ca4-880f-8a064cf1c9af', '97de8939-21e3-498b-9b4b-f1c1e4601ab9', 'everyarrow-platform.toolbar.security.api-keys.new', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('e5cb7f0e-ce61-4b56-822e-54f8304c6ba9', 'e064d86a-2eda-4c92-9f3e-ae61acc635cb', 'everyarrow-platform.toolbar.security.roles.delete', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('f65ab70b-81f7-45bf-83e3-676cad8bbe98', 'eaeeb453-8752-4974-b381-18d54fa3c598', 'everyarrow-platform.toolbar.security.roles.edit', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('7e27688c-d816-446d-bdcf-c5b4eb4d7878', 'dede505f-c4a9-435b-91eb-71783fb608c1', 'everyarrow-platform.toolbar.security.roles.new', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('0d960924-4688-4827-a086-6d0d37d34aa3', 'c97f3cc0-4446-43f1-819e-95a71977f690', 'everyarrow-platform.toolbar.security.users.delete', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('767a4e48-fc61-4c3a-9d8c-81239fbf760c', '07dd1a77-f90e-4ebe-ada9-cc8c3ea18154', 'everyarrow-platform.toolbar.security.users.edit', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('89169337-fecb-423c-8ee6-9fcbb039681a', '04b05a56-3933-4ad2-b2a1-4260a59f3e31', 'everyarrow-platform.toolbar.security.users.new', 'DISPLAY', 'SHOW', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('c0c6d971-58f0-4ade-917e-d4752315fc54', 'd08f111f-16c6-4138-a865-08c5649df628', 'everyarrow_development.tap.delete_customer_server', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('d8e2d148-cd9d-4515-9c27-53c6a67f251f', '68164483-60a7-4fa1-a746-23524afa3c35', 'everyarrow_development.tap.update_customer_server', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('fc737826-b0d1-4b47-875b-4fd8ac867195', 'a7a459eb-a89d-4c41-aa9b-baaabd7cc726', 'everyarrow_development.tap.create_customer_server', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('6dd53fc7-5370-4a3a-8c94-656cfe30fff3', '3fb3822e-6202-48b1-8c15-63361d9c0b1b', 'test_connection', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('8107ba8d-aa4a-4209-b278-60c0ff5087eb', 'b3f88525-88a9-43c0-ae16-f6dbf1a693fe', 'everyarrow_development.tap.delete_orchestration', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('bf7936eb-55d0-40d5-a911-a51f403456bb', '920707ad-90de-4fde-a6ee-384173aee66c', 'everyarrow_development.tap.schedule_pipeline_metadata_group', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('05ee1857-4d1f-46bf-a47c-f27635160743', '371c9c1e-0357-4152-a94a-2aad856ae3e2', 'everyarrow_development.tap.create_orchestration', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('5ffb7de8-17ca-4594-8a01-d8555a66230b', '0d7be80b-99ce-4cee-ba8c-77b52242693b', 'everyarrow_development.tap.delete_pipeline_metadata', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('8d263c83-a053-4d4f-8239-89c00b6a4146', '26e3c81e-d652-4456-af25-035c70c2b7ec', 'everyarrow_development.tap.update_pipeline_metadata', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('21f81ab9-c2cb-4ad6-9513-733e42c59ef9', '8dae20d5-9d09-4ec8-9999-bca2ca292664', 'everyarrow_development.tap.create_pipeline_metadata', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('234d16b7-ad06-49a4-a214-845a31a86d30', 'b24f5043-9f23-41b3-8f56-b62b75c2008d', 'preview', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('451d1d06-acc3-465d-81a5-80ec9dcb057c', '05850e62-5ba9-4622-bd19-f7299d015d43', 'start_pipeline_metadata_group', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('fc5e303a-5052-4620-aad3-aa0766baa3ed', 'c45313a7-ed07-42d1-80bd-199e682306c5', 'security_dev.public.api_keys_delete', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('83559845-09e7-4f1a-9c74-e7363b87d1b7', '97de8939-21e3-498b-9b4b-f1c1e4601ab9', 'security_dev.public.api_keys_insert', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('dcb3adbf-71ce-4302-9d9d-6637969e6c87', 'e064d86a-2eda-4c92-9f3e-ae61acc635cb', 'delete_role', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('8a99e8b3-19b4-4107-b3aa-b760f494f39e', 'eaeeb453-8752-4974-b381-18d54fa3c598', 'update_role', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('ba1a22dc-4005-4035-ae65-d2d2bdbb09d5', 'dede505f-c4a9-435b-91eb-71783fb608c1', 'create_role', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('e83aa464-8e01-48c6-8f78-c0625d471e7f', 'c97f3cc0-4446-43f1-819e-95a71977f690', 'delete_user', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('120155d2-6efb-4f25-b529-198d5652a528', '07dd1a77-f90e-4ebe-ada9-cc8c3ea18154', 'update_user', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true),
	('ab4e787a-3d7b-4d7f-9f53-95d90ba51959', '04b05a56-3933-4ad2-b2a1-4260a59f3e31', 'create_user', 'PRIMARY_SERVICE_CALL', 'ALLOW_SERVICE_CALL', true, '{}', '2026-05-29 17:35:57.289839+00', '2026-05-29 17:35:57.289839+00', true);


--
-- Data for Name: registry_tables; Type: TABLE DATA; Schema: event_manager; Owner: -
--

INSERT INTO event_manager.registry_tables (database_name, schema_name, table_name, generate_insert, generate_update, generate_delete, generate_select_one, generate_select_by_fk, generate_select_by_index, is_delete_soft, is_active, description, last_discovered_at, updated_at, created_at, deactivated_at) VALUES
	
	('EveryArrow', 'app_security', 'capability', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'client', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'customer', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'principal', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'principal_credential', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'principal_identity', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'principal_role_assignment', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'role', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'role_capability_mapping', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'app_security', 'role_template', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'connector', 'customer_server', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'everyarrow_reset_log', true, true, false, true, true, true, false, false, NULL, '2026-06-17 06:05:58.525517+00', '2026-06-17 06:31:34.611261+00', '2026-06-17 06:30:21.907367+00', '2026-06-17 06:31:34.611261+00'),
	('EveryArrow', 'event_manager', 'mvp_population_log', true, true, false, true, true, true, false, false, NULL, '2026-06-17 06:05:58.525517+00', '2026-06-17 06:31:34.611261+00', '2026-06-17 06:30:21.907367+00', '2026-06-17 06:31:34.611261+00'),
	('EveryArrow', 'connector', 'server_strategies', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'connector', 'supported_server_properties', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'connector', 'supported_servers', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'code_template', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'console', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'console_route', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'console_user', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'console_zone', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'ea_application', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'wizard', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'zone_item', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'console', 'zone_item_capability_requirement', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'model', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'model_version', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'source_inventory_run', true, true, false, true, true, true, false, false, NULL, '2026-06-17 06:05:58.525517+00', '2026-06-17 06:31:34.611261+00', '2026-06-17 06:30:21.907367+00', '2026-06-17 06:31:34.611261+00'),
	('EveryArrow', 'event_manager', 'source_inventory_schema', true, true, false, true, true, true, false, false, NULL, '2026-06-17 06:05:58.525517+00', '2026-06-17 06:31:34.611261+00', '2026-06-17 06:30:21.907367+00', '2026-06-17 06:31:34.611261+00'),
	('EveryArrow', 'event_manager', 'source_inventory_table', true, true, false, true, true, true, false, false, NULL, '2026-06-17 06:05:58.525517+00', '2026-06-17 06:31:34.611261+00', '2026-06-17 06:30:21.907367+00', '2026-06-17 06:31:34.611261+00'),
	('EveryArrow', 'event_manager', 'project_artifact', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'project_endpoint', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'registry_functions', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'registry_tables', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'schema_mapping_document', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'schema_mapping_entry', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'service_call_log', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'event_manager', 'service_call_type', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'perch', 'delete_instrument_execution', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'perch', 'environment', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'perch', 'instrument_execution', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'perch', 'instrument_unit', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'perch', 'instrumentation_alert', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'pipeline', 'pipeline_metadata', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'pipeline', 'pipeline_metadata_dependency', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'pipeline', 'pipeline_metadata_group', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'pipeline', 'pipeline_metadata_group_mapping', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'pipeline', 'pipeline_metadata_group_notifications', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'pipeline', 'pipeline_metadata_group_schedule', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL),
	('EveryArrow', 'pipeline', 'pipeline_metadata_status', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL);
INSERT INTO event_manager.registry_tables (database_name, schema_name, table_name, generate_insert, generate_update, generate_delete, generate_select_one, generate_select_by_fk, generate_select_by_index, is_delete_soft, is_active, description, last_discovered_at, updated_at, created_at, deactivated_at) VALUES
	
	('EveryArrow', 'event_manager', 'project', true, true, false, true, true, true, false, true, NULL, '2026-07-03 17:40:39.217526+00', '2026-07-03 17:40:39.217526+00', '2026-06-17 06:30:21.907367+00', NULL);


--
-- Data for Name: service_call_type; Type: TABLE DATA; Schema: event_manager; Owner: -
--

INSERT INTO event_manager.service_call_type (id, registry_owner, source_id, name, comments, created_by_id, last_modified_by_id, last_updated_date, service_call_code, console_id, app_id, is_auth_protected, onboarding_required, required_acr_level) VALUES
	('1d8ee410-d884-47be-89b8-fabfc847dff1', 'console', 397, 'get_resource_fields', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('6eb2c628-87bf-434c-a3de-36e5435868b3', 'console', 265, 'get_console', NULL, NULL, NULL, NULL, 'Q', 43, NULL, false, false, 0),
	('3fb863f2-c310-4a4c-90b6-2b2729109952', 'console', 398, 'get_instrument_executions', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('52da064d-1798-4e0f-bbfb-44c7ad0f7e68', 'console', 269, 'get_connections', NULL, NULL, NULL, NULL, 'Q', 43, NULL, false, false, 0),
	('243d6180-e4d9-4b29-b7d6-df78e744473e', 'console', 270, 'get_server_resources', NULL, NULL, NULL, NULL, 'Q', 43, NULL, false, false, 0),
	('8791b6ba-4d94-4e45-b911-77d0c4ead474', 'console', 271, 'test_connection', NULL, NULL, NULL, NULL, 'E', 43, NULL, false, false, 0),
	('7bf98962-1745-4c20-9bef-d9f58aa4e827', 'console', 389, 'book_demo', NULL, NULL, NULL, NULL, 'E', 57, NULL, false, false, 0),
	('9a7bc796-c07d-42cf-aabf-c06b37bc4369', 'console', 352, 'get_console', NULL, NULL, NULL, NULL, 'Q', 53, NULL, false, false, 0),
	('1144bb68-8ffc-4d00-9856-41dc6dfe2862', 'console', 303, 'get_console', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('0cf27cdc-b801-406c-9564-85f8508600ad', 'console', 390, 'book_demo_partial', NULL, NULL, NULL, NULL, 'E', 57, NULL, false, false, 0),
	('f58028c8-779c-4d56-ae57-6c527a15ea4c', 'console', 306, 'get_applications', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('1badd126-5360-45b0-97f3-9b23c1e99a68', 'console', 307, 'update_application', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('ebdfe9e9-ea0e-48a8-8366-e93b3777a2be', 'console', 308, 'get_consoles', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('6d243744-39b5-450c-955c-fa66539cf0fd', 'console', 309, 'update_console', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('20d0e296-e319-4191-8336-65ef4a98a88d', 'console', 310, 'get_console_zone_object', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('7a8d7e93-0090-43b5-b99c-1fcd85cab651', 'console', 311, 'update_console_zone_object', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('7d201086-cd26-4c0a-b570-e1ee2648e2bd', 'console', 312, 'delete_console_zone_object', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('c2f01007-d7e2-4ff5-a07b-4c6389f351c5', 'console', 313, 'update_user', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('c4920338-8a68-41d6-953a-fc33d636833f', 'console', 314, 'delete_user', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('bea5dba1-ceba-4db2-bbc3-e353afba5370', 'console', 315, 'create_user', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('7e8b130c-68f3-410a-ae3d-0f83d937c5e0', 'console', 316, 'get_users', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('81584723-9661-4b13-b85e-f227e209c5ef', 'console', 317, 'update_role', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('ff93b345-7ef2-4ea1-90a1-751c600c5916', 'console', 320, 'get_roles', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('656743c6-1b99-46d1-b0f5-43cfd5f9d77b', 'console', 318, 'delete_role', NULL, NULL, NULL, NULL, 'Q', 32, NULL, false, false, 0),
	('f86ca662-f123-47cd-a73c-4534be30d32f', 'console', 356, 'get_supported_servers_with_properties', NULL, NULL, NULL, NULL, 'Q', 43, NULL, false, false, 0),
	('27c3ebde-d4d0-4437-a554-bf2545f9030c', 'console', 319, 'create_role', NULL, NULL, NULL, NULL, 'E', 32, NULL, false, false, 0),
	('7ca924ef-d835-4876-89d2-eae0887ab694', 'console', 364, 'get_server_strategies', NULL, NULL, NULL, NULL, 'Q', 43, NULL, false, false, 0),
	('f7f49e67-6170-4035-8d43-5c1d1e8dbf93', 'console', 264, 'get_user_cmd', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('33b32074-b75b-4cbd-8ab5-500ce912231b', 'console', 272, 'has_customer_onboarded', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('27ee3f69-af2e-4d93-9f7a-131899cc2a93', 'console', 274, 'get_pipeline_metadata_groups', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('ebf62d01-d936-406d-8400-a2c251ac8da2', 'console', 276, 'create_pipeline_metadata_group', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('d030d05a-470f-4487-a0f1-1293f131f2a7', 'console', 277, 'get_pipeline_metadata_group_schedules', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('b6f271df-ef02-4f7d-b840-cdb7b0a2101c', 'console', 278, 'schedule_pipeline_metadata_group', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('9aeb65c2-e2db-4500-9572-483deffddfd6', 'console', 279, 'update_pipeline_metadata_group_schedule', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('7eed9839-332b-42dd-90de-ca2a440984f9', 'console', 266, 'get_roles', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('93cec2fc-d9e8-4ff2-926f-d4e4ebfb647b', 'console', 267, 'get_users', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('ba7ae0e6-615d-406c-9b94-01e4fc168189', 'console', 268, 'get_console_zone_object', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('6b09385e-9618-461d-b841-edcd9553d886', 'console', 254, 'create_console_zone_object', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('5ccca34a-962e-48f4-bb93-a7a73270619d', 'console', 280, 'get_consoles', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('a4bbbed8-be6b-4e82-af95-4c0ceb24a48a', 'console', 281, 'get_environments', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('cd98c55f-2dcd-4fce-bb41-b02df42bf89c', 'console', 282, 'get_groups', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('cda2469a-136d-408f-96c0-bdc1d5216e0a', 'console', 275, 'get_pipeline_metadata_group', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('54247f77-4c2b-40fd-80ea-1811c5273824', 'console', 283, 'get_jobs', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('7a959cb6-b709-4271-9d05-048e151b6433', 'console', 284, 'get_tasks', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('44a76ada-bcb4-4dc7-8022-567b3c72e4dc', 'console', 285, 'get_instrument_executions_by_parent_id', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('5b725799-0839-4b7a-a2bf-387ada1c6fe5', 'console', 286, 'get_all_instrument_unit_application_names', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('33933822-a679-4ccb-8e64-56cfac515eb7', 'console', 287, 'get_all_instrument_unit_system_names', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('5c21226d-332d-4ec1-bc0c-a3f37029a44e', 'console', 288, 'get_recent_job_executions_count', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('f36adf89-698d-4355-ace2-d3c4e189a3ba', 'console', 289, 'get_job_success_rate', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('11f57a38-b301-4ebd-ba08-188c21c5e5a8', 'console', 290, 'get_latest_executions', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('0c026878-8dae-4c0f-8994-425ca85a58dc', 'console', 291, 'get_jobs_success_rate', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('cab87304-494b-47eb-b3b2-b4d2acfc1696', 'console', 292, 'get_job_executions_count', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('657dfffd-184f-4100-8537-f53a87fa78d9', 'console', 293, 'get_latest_job_executions', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('db9d7e28-24d2-483c-88ca-656860a6c74c', 'console', 294, 'get_slowest_jobs', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('8e51a5e3-4db7-4761-a8ea-1068a62b7dfc', 'console', 295, 'get_fastest_jobs', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('f7e376ed-9ea7-4827-ab41-966be19e88fe', 'console', 259, 'delete_console_zone_object', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('05889945-29bf-4bb7-96f7-235e598b1e9c', 'console', 125, 'batch_event', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('a57c718c-57ce-4508-aead-83f953015caa', 'console', 126, 'batch_query', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('56f71ef2-ecd7-464a-a279-5d5cbf72af05', 'console', 127, 'can_user_access_feature', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('f5ea8d9e-418f-4131-91d7-f68d6147d28c', 'console', 296, 'get_least_executed_jobs', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('c5f30f86-f55b-463a-8002-fc57c65bdb28', 'console', 129, 'create_chat_log', 'Add chat log', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-18 16:12:14.198457', 'E', 13, 1, true, true, 1),
	('c0ef6402-d692-48b1-b076-6fe62fbf2855', 'console', 132, 'create_feature', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('f03cac2d-123d-4bdc-a330-7a25f8985c55', 'console', 260, 'test_connection', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('fa15889c-e723-44bf-816b-3e960f26bfcf', 'console', 263, 'get_templates', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('f01f64f4-2b52-410e-bced-926d30614cc3', 'console', 297, 'get_most_executed_jobs', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('4f8aa1b0-cabd-41c0-9977-a1e3ce644ca5', 'console', 248, 'get_console', 'Retrieve the console details based on console URL', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 13, 1, true, true, 1),
	('9b0dcb08-80eb-42e0-b00b-330d7740c72d', 'console', 136, 'create_role', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('b4f55eb7-a412-4233-948d-cff356feb12c', 'console', 221, 'update_feature', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('04d9802d-6ceb-4d4d-8c96-ec376748bd33', 'console', 222, 'update_feature_roles', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('6e2ca945-6428-4fc4-ae6c-7c1324f40e0c', 'console', 226, 'update_role', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('eed358ca-bce0-4a7c-bd9d-1ad2bda3f6c2', 'console', 228, 'update_user', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('3ff25b01-32aa-42fe-9a90-d1b569a21aa9', 'console', 231, 'update_user_roles', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('0d9c0f8f-047b-4f38-a020-d42e44e5701e', 'console', 233, 'get_users', 'Retrieve list of console users', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 13, 1, true, true, 1),
	('2d7746fd-61d6-427e-ba28-a22995b3df92', 'console', 235, 'get_service_call_type', 'Retrieve list of service call types', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 13, 1, true, true, 1),
	('aeb17dde-f7bb-4424-be09-f51f9dcc507c', 'console', 236, 'get_service_call_log', 'Retrieve list of service call logs', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 13, 1, true, true, 1),
	('b273b940-2e2a-4022-b061-a682fcc67520', 'console', 128, 'create_application', 'Add a new application', NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('55b0ab76-aeec-47cf-a32f-d8f6a23f14bb', 'console', 250, 'create_console', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('df5a72c7-5150-4842-b38e-8ac61e99ad59', 'console', 251, 'update_application', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('368ab39f-367b-43af-9cf3-d5386eda472f', 'console', 252, 'update_console_zone_object', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('f03b89ad-7cc5-4cdb-a9f1-d03c84484988', 'console', 253, 'update_console', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('b7809322-e4dd-4656-8dff-33b056bbdcd9', 'console', 234, 'get_console_zone_object', 'Retrieve list of console zone objects', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 13, 1, true, true, 1),
	('f3131fd6-570f-4aed-8d5e-7d0a6354bf8c', 'console', 299, 'get_slowest_jobs_by_average_duration', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('3314c9f5-d862-455f-ac61-354795bf7ce3', 'console', 273, 'complete_onboarding', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('1b818385-6410-4e43-a1bc-9a8eac6c73ad', 'console', 354, 'has_customer_onboarded', NULL, NULL, NULL, NULL, 'Q', 53, NULL, true, false, 1),
	('773139bf-e9b9-4e52-85bd-b474b30710e1', 'console', 300, 'get_fastest_jobs_by_average_duration', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('4a5d2c5e-5331-4fd6-ac69-cca4e81f9fdd', 'console', 298, 'get_jobs_with_most_errors', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('8b9e3b4a-15c4-4c72-8cb3-8be380f398bc', 'console', 301, 'get_job_executions_count_grouped_by_date', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('181112bb-c63d-4dc9-a0b7-0e00605262d5', 'console', 302, 'get_job_executions_average_duration_grouped_by_date', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('21ea1489-c99b-42de-9a38-f7a29177e8a0', 'console', 304, 'get_user_cmd', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, false, 1),
	('d53b5b4f-f3c6-4cab-a786-774d15870265', 'console', 305, 'has_customer_onboarded', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, false, 1),
	('5168a493-d29e-4e4d-aeff-0ad92c13a8ac', 'console', 321, 'create_console', NULL, NULL, NULL, NULL, 'E', 32, 1, true, true, 1),
	('8d6c499d-4ceb-49e4-a15b-09fe6b14c4a8', 'console', 322, 'get_user_tier_feature_usage', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('b57cbb7f-b0b2-4ec6-81d4-3ef755edba75', 'console', 323, 'get_pipeline_metadata_groups', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, false, 1),
	('432ed2e3-948e-418e-994d-35b13ee8515c', 'console', 324, 'get_environments', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('08fed672-9bb4-46f5-9f5a-0a88a0a190b4', 'console', 325, 'get_groups', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('7b7da5e3-2125-42ae-a152-f9ac0f73b6c6', 'console', 326, 'get_jobs', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('982ce729-5331-476d-9ddd-a5e994b3e7f9', 'console', 327, 'get_tasks', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('262fa49e-d90e-4d8d-89da-ea15bd867c36', 'console', 328, 'get_instrument_executions_by_parent_id', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('798f28fd-19ea-4466-81a2-db5eae8cc573', 'console', 329, 'get_all_instrument_unit_application_names', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('9f6ed6ae-f084-438e-aac2-ba3dd631da83', 'console', 330, 'get_all_instrument_unit_system_names', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1);
INSERT INTO event_manager.service_call_type (id, registry_owner, source_id, name, comments, created_by_id, last_modified_by_id, last_updated_date, service_call_code, console_id, app_id, is_auth_protected, onboarding_required, required_acr_level) VALUES
	('0a5c5813-f279-4121-a8e4-7012991e1ab7', 'console', 331, 'get_recent_job_executions_count', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('ce0f7206-80a8-4475-a859-b8c941547e41', 'console', 332, 'get_job_success_rate', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('3aa124a8-3d9d-46d7-9868-7aaa90890f00', 'console', 333, 'get_latest_executions', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('961dd91b-993d-427a-aaf8-d9c71bf4533e', 'console', 334, 'get_jobs_success_rate', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('53af371c-7b75-4b9f-ae5e-d616136e719b', 'console', 335, 'get_job_executions_count', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('6775da4b-747d-48d1-b91e-7f968114ec32', 'console', 336, 'get_latest_job_executions', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('97aa309b-ba41-45ca-a672-49730645607e', 'console', 337, 'get_slowest_jobs', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('0347a6ee-97ee-4c46-927d-463e8389d785', 'console', 338, 'get_fastest_jobs', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('8c5d3ed1-755a-42c4-ac63-51a02c6eb522', 'console', 339, 'get_least_executed_jobs', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('5abf3acd-7bd6-414c-a227-bfa51c0cae30', 'console', 340, 'get_templates', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('7c5fa156-7891-4215-9d0e-e9dec0f8fe90', 'console', 341, 'get_most_executed_jobs', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('b39816bc-3868-4f88-9752-e95a5da3a9c8', 'console', 353, 'get_user_cmd', NULL, NULL, NULL, NULL, 'Q', 53, NULL, true, false, 1),
	('0b9af3cc-9478-4740-bae7-b71766740621', 'console', 369, 'get_pipeline_group_instrument_unit_executions', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('71d07e60-368d-4702-b68f-2b556fd6d057', 'console', 368, 'get_pipeline_group_execution_dag', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('5b6b0bc7-255a-44ce-9d39-e862a9fc47dd', 'console', 262, 'get_pipeline_metadatas', 'Retrieve the pipeline metadatas', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 43, 1, true, true, 1),
	('ccbe6284-14af-4483-9162-bcbdebf86adb', 'console', 379, 'preview', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('83c836c9-ca30-4ce7-bf7e-307da18aebed', 'console', 392, 'api_keys_get_all_for_user', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('8f56403f-c5ee-41f7-bad2-caa0b23ced9f', 'console', 393, 'api_keys_delete', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('2d6f29b0-bef7-4e5e-8bc8-53c1732da887', 'console', 395, 'api_keys_insert', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('50407de1-15fc-40a7-a9f6-d7e2880611bb', 'console', 249, 'get_console_details', 'Retrieve the console menu', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 13, 1, true, true, 1),
	('d425f138-ed9f-4df9-9416-960b72ff12e9', 'console', 342, 'get_slowest_jobs_by_average_duration', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('21a2b8ec-2494-46b7-ba71-db19c26ab9e3', 'console', 343, 'get_fastest_jobs_by_average_duration', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('c707a487-a5b0-436a-9f78-160d6e56cf90', 'console', 344, 'get_jobs_with_most_errors', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('6cb7fdfe-4d21-4fb6-adbe-f8f5aa5ffa33', 'console', 345, 'get_job_executions_count_grouped_by_date', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('05157733-2b71-41e6-9b9e-ceb255f75dc8', 'console', 346, 'get_job_executions_average_duration_grouped_by_date', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('27bbafc6-5e67-4811-8345-7d5a3b80bd10', 'console', 347, 'get_user_tier_feature_usage', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, true, 1),
	('a813420f-6d27-4309-97f3-b9b24cd01354', 'console', 348, 'get_pipeline_metadata_group', NULL, NULL, NULL, NULL, 'Q', 32, NULL, true, false, 1),
	('d7f30c86-676d-431b-9845-623cfe00499e', 'console', 246, 'get_consoles', 'Retrieve list of consoles', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 13, 1, true, true, 1),
	('e6107d9f-9a53-4140-a5c1-bc95cde3a27a', 'console', 247, 'create_service_call_type', 'Add event/serivce-call type', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-18 16:12:14.198', 'E', 13, 1, true, true, 1),
	('3bc21749-f8a7-4979-92bd-624b048d48a9', 'console', 138, 'create_template', 'Create template for wizard', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-02 05:45:45.747275', 'E', 13, 1, true, true, 1),
	('0a88598b-34ba-4192-86ad-0973a37c641f', 'console', 139, 'create_user', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('1e181a20-60cb-4396-b8d0-169800500232', 'console', 140, 'create_wizard', 'Create Wizard', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:10:19.239621', 'E', 13, 1, true, true, 1),
	('7f40077c-7bc9-445b-bb18-eb77c129c2fa', 'console', 141, 'delete_application', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('f99296e0-82b2-49e8-8c15-6ecd455e112e', 'console', 145, 'delete_feature', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('c852f272-9bce-4fb6-9c64-285a0751a004', 'console', 149, 'delete_role', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('c486b7f3-e0a2-4fcb-a33a-70bd651c3f2b', 'console', 151, 'delete_user', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('169824d3-2f08-4e44-9e07-c465e1826bfe', 'console', 154, 'generate_site', NULL, NULL, NULL, NULL, 'E', 13, 1, true, true, 1),
	('50e24a04-80fa-4842-866f-c082dbb66a81', 'console', 157, 'get_applications', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('b22a069a-ce4c-4872-a061-4395c33e758b', 'console', 161, 'get_chat_logs', 'Retrieve chat logs', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-18 16:12:59.808331', 'Q', 13, 1, true, true, 1),
	('67183edf-7d74-4d53-8d70-dcbac65a7342', 'console', 162, 'get_ec2_instances_info', 'placeholder', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-06-27 02:30:28.73105', 'Q', 13, 1, true, true, 1),
	('84207de1-dc7e-4d5a-bd0d-997e878418a6', 'console', 163, 'get_ec2_instance_status', 'placeholder', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-06-27 02:30:52.215494', 'Q', 13, 1, true, true, 1),
	('e48a34ee-435c-4213-88c7-9124efb61066', 'console', 169, 'get_feature_roles', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('30b1fca7-ace0-4d89-8848-9e61051b5048', 'console', 170, 'get_features', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('247188b3-109b-4d75-b687-450af81fe320', 'console', 177, 'get_menu', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('eda2c444-9863-4237-972b-f661c56b07c4', 'console', 190, 'get_roles', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('d2e23caf-9682-483a-bdf8-49936944dfd0', 'console', 198, 'get_templates', 'Retrieve list of templates', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814127', 'Q', 13, 1, true, true, 1),
	('ddaa5be0-4d21-40b5-a160-393af9492b0d', 'console', 199, 'get_user', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('b18021da-3b1a-40d4-b235-687a4cdb350b', 'console', 201, 'get_user_roles', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('966e39d1-6e7d-4721-aa33-e150106b7952', 'console', 203, 'get_wizards', 'Retrieve list of wizards', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:29.859641', 'Q', 13, 1, true, true, 1),
	('8e236605-9c8a-4bb2-be7c-4ab99dce6419', 'console', 205, 'is_console_owner', NULL, NULL, NULL, NULL, 'Q', 13, 1, true, true, 1),
	('2876f8de-d5c6-4d5b-967d-10e54d40da8e', 'console', 212, 'stop_ec2_instance', '.', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-06-27 02:32:41.878715', 'E', 13, 1, true, true, 1),
	('a72d53f0-0ccf-42ba-a195-e6b8e2d9366a', 'console', 355, 'get_available_servers', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('2ed53bcf-5045-4ee5-86c8-737846484b60', 'console', 385, 'get_pipeline_errors', 'Retrieve a pipeline''s errors', NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('961f8557-e324-400a-9f06-0c46a9d0651c', 'console', 386, 'get_last_visited_url', 'Retrieve the last visited URL of the user', NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('8cd47362-e10d-47a8-8ba8-d42da59f40e9', 'console', 387, 'update_last_visited_url', 'Update the last visited URL of the user', NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('cafc59fa-cea8-491f-af2a-3ef2e9e55a4c', 'console', 358, 'create_customer_server', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('14193e95-9952-4bae-bcb9-56cdecc28fba', 'console', 357, 'get_customer_servers', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('8f665d9d-d351-4a30-bd41-e6634e4d8a6f', 'console', 359, 'delete_customer_server', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('99bb0e37-dfdf-41aa-9bbe-d14f09f1a371', 'console', 360, 'create_console_zone_object', NULL, NULL, NULL, NULL, 'E', 32, NULL, true, true, 1),
	('533a78b4-f01e-4fe3-8434-05a2d610e8f6', 'console', 361, 'update_customer_server', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('cbcf8888-4cb5-4737-b106-3aecd748d315', 'console', 362, 'start_pipeline_metadata_group', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, false, 1),
	('fd25beee-7bae-4e51-b34a-394b326db1a3', 'console', 388, 'update_instrument_execution_error', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('24fcb63a-182b-484b-91a9-6603c239a584', 'console', 366, 'get_pipeline_metadata', 'Retrieve a pipeline metadata', 'f39f4dec-9cbe-4434-8263-ffbf19ade86b', NULL, '2023-08-12 19:01:15.814', 'Q', 43, 1, true, true, 1),
	('edd066ca-39f4-44c7-b23e-5785ed50ea2f', 'console', 365, 'get_orchestrations_metrics', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('5f1caa8b-b79f-4991-bf00-6737a1e4477c', 'console', 367, 'get_instrument_unit_executions', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('db53975c-51f2-4dec-b5f4-ecaddbcd5f1f', 'console', 370, 'get_user_roles', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('dc0647cc-3f4a-45d8-a490-261e03b38591', 'console', 371, 'delete_console_user_role', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('3b6c0d8c-95a3-4db1-a2ef-0b505e3e94c0', 'console', 372, 'create_console_user_role', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('a5edb240-a5c9-4abe-9cb9-5d8f14f70a68', 'console', 374, 'get_pipeline_metadata_group_dag', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('017437cc-5527-4cd6-9610-775fa70d37ee', 'console', 378, 'get_pipeline_metadata_names', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, true, 1),
	('7cf54365-6245-4b68-8f6f-070580f21c8a', 'console', 380, 'create_orchestration', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('b5dc4662-b61d-4c0b-8db6-bcb1db8a5345', 'console', 381, 'delete_orchestration', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('8b464f52-02ef-465a-b4df-d1f0750f621c', 'console', 382, 'add_pipeline_metadata_mapping', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('1a946ae1-710b-45f1-baf9-16d411d106b2', 'console', 383, 'delete_pipeline_metadata_mapping', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('e9fd3217-b535-4804-825a-c798e55ddc79', 'console', 384, 'update_pipeline_metadata_dependencies', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('b1fd4670-8cd1-48d0-9382-d82edba9d30f', 'console', 396, 'application_select_all', NULL, NULL, NULL, NULL, 'Q', 43, NULL, true, false, 1),
	('52ef9e69-d034-44b6-bb33-a04baee351cf', 'console', 375, 'create_pipeline_metadata', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('4eeed9ca-bd2c-4712-9d5a-95df339b3c4d', 'console', 376, 'update_pipeline_metadata', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 2),
	('159e5955-e561-4fa6-b13d-3817c18d41f8', 'console', 377, 'delete_pipeline_metadata', NULL, NULL, NULL, NULL, 'E', 43, NULL, true, true, 1),
	('e8b4e980-c7a7-4890-811d-f9ed4ffe47fa', 'perch', 1, 'start_group', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('786ed2e6-c4e6-4a99-863f-5e552575615b', 'perch', 2, 'start_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('16043a80-092a-44cb-ad64-e559901f0cce', 'perch', 3, 'start_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('7a050c42-3716-4689-8ec8-aa2fffadb141', 'perch', 4, 'end_group', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('c490cbfb-9cc0-4609-b93d-59334cea8bc0', 'perch', 5, 'end_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('abecef39-9ec3-469c-a9c5-7f3f56feb317', 'perch', 6, 'end_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('62d7fc4e-ccfc-4954-81de-fde2ed2086d2', 'perch', 7, 'create_group', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('7f50fb33-d07a-4166-9a03-b925583b6773', 'perch', 8, 'create_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('df2ae34c-ed46-48aa-bb19-d2909974a10d', 'perch', 9, 'create_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('8df8116c-642e-4d9a-a9d3-63afc8202729', 'perch', 10, 'delete_group', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('3c0f7b6d-e876-4729-bfe7-d4c3b1da2ebb', 'perch', 11, 'delete_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('39a02b8d-96e3-4813-bf2b-173ffc5d0213', 'perch', 12, 'delete_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('c02a54e1-0754-49f1-ac4e-02f7aa19a792', 'perch', 13, 'update_group', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('b6673277-b69c-4653-b213-58e022f6bcbf', 'perch', 14, 'update_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('61ad22cf-c520-4a68-adc5-46db2952a337', 'perch', 15, 'update_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('9b42c77d-1a6a-4f47-9716-35f7c0818cf4', 'perch', 16, 'add_messages_to_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('e301c9cf-27a2-47aa-bdb6-67d77bfc2ecb', 'perch', 17, 'add_messages_to_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('57f53594-9d9f-4c15-a94a-d9cf2cd9995b', 'perch', 18, 'add_statistics_to_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('e45dfab2-022e-4f30-ae76-e7e53fe12a52', 'perch', 19, 'add_statistics_to_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL),
	('a01c50dc-40ae-4650-82f6-194c15a4fe5b', 'perch', 20, 'get_group', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('fe091a6f-ae90-4d50-b33e-1d91c9b04b2e', 'perch', 21, 'get_job', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL);
INSERT INTO event_manager.service_call_type (id, registry_owner, source_id, name, comments, created_by_id, last_modified_by_id, last_updated_date, service_call_code, console_id, app_id, is_auth_protected, onboarding_required, required_acr_level) VALUES
	('d8618ad9-343e-463d-84b3-065c7c17414b', 'perch', 22, 'get_task', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('3cf77137-a5af-412f-a157-1f725a764b17', 'perch', 23, 'get_group_by_name', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('5b183054-72da-4def-b136-8ac3c564dd10', 'perch', 24, 'get_job_by_name', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('7193a72b-0b0e-4dd8-a9c2-907c390093f6', 'perch', 25, 'get_task_by_name', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('5d2c1230-66a8-4137-a814-f6f911fdfd69', 'perch', 26, 'get_groups', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('ff5937b6-86bf-4537-badb-7905cbc7c15a', 'perch', 27, 'get_jobs', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('553ee9a4-815c-4a34-a9ee-92af9d3adb65', 'perch', 28, 'get_tasks', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('b4c3f9b7-7fa1-4dd4-a605-e058f9b709f1', 'perch', 29, 'get_instrument_unit_executions', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('1e3f87ac-5214-4de2-b3a7-8267d7533900', 'perch', 30, 'get_instrument_executions', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('fe930d31-2a15-429f-882d-4be4e63dbe96', 'perch', 31, 'get_instrument_executions_by_parent_id', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('7a046205-0a37-429c-82e7-b6f38e719a30', 'perch', 32, 'get_fastest_jobs', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('c1b9530d-5d6f-4873-993a-c4b6dba2bd82', 'perch', 33, 'get_slowest_jobs', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('f9a65330-c23f-4806-bb3c-82546cb925b8', 'perch', 34, 'get_fastest_jobs_by_average_duration', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('39c44662-56f9-44de-a4d2-235a17702a1a', 'perch', 35, 'get_slowest_jobs_by_average_duration', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('7256a2b8-b337-4d69-bfed-8f1cc0df22e0', 'perch', 36, 'get_most_executed_jobs', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('338e1f72-8523-473d-8b76-60773292667e', 'perch', 37, 'get_least_executed_jobs', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('1571f6e0-6892-49f0-9d23-5b0ae9717a3e', 'perch', 38, 'get_jobs_with_most_errors', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('89e611b1-f87d-41fa-9f49-9b1ae6065690', 'perch', 39, 'get_jobs_success_rate', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('431ff758-6434-423a-9c9a-ee45d4ea8194', 'perch', 40, 'get_all_instrument_unit_system_names', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('969a30ee-80bc-459f-91e3-6defc0ee4c7f', 'perch', 41, 'get_all_instrument_unit_application_names', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('e6a48657-8b15-4b9a-80cd-d366ececabed', 'perch', 42, 'get_job_executions_count_grouped_by_date', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('68863ff3-6eb7-4b74-bd29-cc6a7481dc4a', 'perch', 43, 'get_job_executions_average_duration_grouped_by_date', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('3fdd23cb-be0d-457d-afb4-ae525b53aa7d', 'perch', 44, 'get_environments', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('058e03b7-5050-494c-ad6a-f930eb051c72', 'perch', 45, 'get_job_executions_count', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('c9155d1f-5208-4d3f-b41e-a8dc77ce4067', 'perch', 46, 'get_latest_job_executions', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('e301bf24-9d6c-4e3a-b6e6-e473a71391ec', 'perch', 47, 'get_jobs_metrics', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('eefa5802-9e81-4edf-aa5d-106fa9bd072d', 'perch', 48, 'get_instrument_unit_last_executions_by_name', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'Q', NULL, NULL, true, true, NULL),
	('094a7891-a30d-4ed6-9e6f-67db09de1569', 'perch', 49, 'create_group_and_jobs', NULL, NULL, NULL, '2025-06-05 00:35:42.498678', 'E', NULL, NULL, true, true, NULL);


--
-- PostgreSQL database dump complete
--

\unrestrict 8yA3rTXp5ltFbB7r8hZkHaHVjHZs7INBxedn44ikNxYLq5fgl9q6O3yig1ZTw0C

-- Installer-safe platform identities. These are deterministic bootstrap rows,
-- not a copy of New-Monolith users, customers, credentials, or assignments.
DO $bootstrap$
DECLARE
    v_client_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e101'::uuid;
    v_customer_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e102'::uuid;
    v_customer_principal_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e103'::uuid;
    v_service_principal_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e104'::uuid;
    v_owner_principal_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e105'::uuid;
    v_owner_role_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e201'::uuid;
    v_service_role_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e202'::uuid;
    v_billing_role_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e203'::uuid;
    v_owner_assignment_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e301'::uuid;
    v_service_assignment_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e302'::uuid;
    v_billing_assignment_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e303'::uuid;
    v_owner_identity_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e401'::uuid;
    v_service_identity_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e402'::uuid;
    v_service_credential_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e501'::uuid;
    v_owner_email text := NULLIF(current_setting('everyarrow.bootstrap.owner_email', true), '');
    v_owner_subject text := NULLIF(current_setting('everyarrow.bootstrap.owner_subject', true), '');
    v_owner_name text := COALESCE(
        NULLIF(current_setting('everyarrow.bootstrap.owner_name', true), ''),
        v_owner_email,
        'Installation Owner'
    );
    v_service_hash text := NULLIF(
        current_setting('everyarrow.bootstrap.service_worker_api_key_hash', true),
        ''
    );
    v_service_key_prefix text := COALESCE(
        NULLIF(current_setting('everyarrow.bootstrap.service_worker_key_prefix', true), ''),
        'ea_svc_'
    );
BEGIN
    INSERT INTO app_security.client (
        id, client_name, email, company_name, has_onboarded,
        created_at, updated_at, is_active_row
    )
    VALUES (
        v_client_id, 'EveryArrow Platform', 'platform@everyarrow.internal',
        'EveryArrow', true, now(), now(), true
    )
    ON CONFLICT (id) DO UPDATE
    SET client_name = EXCLUDED.client_name,
        email = EXCLUDED.email,
        company_name = EXCLUDED.company_name,
        has_onboarded = true,
        updated_at = now(),
        is_active_row = true;

    INSERT INTO app_security.principal (
        id, principal_type, display_name, home_customer_id, email,
        created_at, updated_at, is_active_row, is_human, is_internal, source_reference
    )
    VALUES (
        v_customer_principal_id, 'customer', 'EveryArrow Platform', NULL,
        'platform@everyarrow.internal', now(), now(), true, false, true,
        'bootstrap:platform_customer'
    )
    ON CONFLICT (id) DO UPDATE
    SET display_name = EXCLUDED.display_name,
        email = EXCLUDED.email,
        source_reference = EXCLUDED.source_reference,
        updated_at = now(),
        is_active_row = true;

    INSERT INTO app_security.customer (
        id, client_id, customer_name, email, company_name, has_onboarded,
        created_at, updated_at, is_active_row, principal_id
    )
    VALUES (
        v_customer_id, v_client_id, 'EveryArrow Platform',
        'platform@everyarrow.internal', 'EveryArrow', true,
        now(), now(), true, v_customer_principal_id
    )
    ON CONFLICT (id) DO UPDATE
    SET client_id = EXCLUDED.client_id,
        customer_name = EXCLUDED.customer_name,
        email = EXCLUDED.email,
        company_name = EXCLUDED.company_name,
        has_onboarded = true,
        principal_id = EXCLUDED.principal_id,
        updated_at = now(),
        is_active_row = true;

    UPDATE app_security.principal
    SET home_customer_id = v_customer_id,
        updated_at = now()
    WHERE id = v_customer_principal_id;

    INSERT INTO app_security.principal (
        id, principal_type, display_name, home_customer_id, email,
        auth_provider, auth_provider_subject, created_at, updated_at,
        is_active_row, is_human, is_internal, source_reference
    )
    VALUES (
        v_service_principal_id, 'service', 'Event Manager Service Worker',
        v_customer_id, 'event-manager-service@everyarrow.internal',
        'api_key', 'event-manager-service', now(), now(),
        true, false, true, 'bootstrap:event_manager_service_worker'
    )
    ON CONFLICT (id) DO UPDATE
    SET display_name = EXCLUDED.display_name,
        home_customer_id = EXCLUDED.home_customer_id,
        email = EXCLUDED.email,
        auth_provider = EXCLUDED.auth_provider,
        auth_provider_subject = EXCLUDED.auth_provider_subject,
        source_reference = EXCLUDED.source_reference,
        updated_at = now(),
        is_active_row = true;

    INSERT INTO app_security.principal_identity (
        id, principal_id, identity_type, provider, provider_subject,
        email, username, created_at, updated_at, is_active_row, source_reference
    )
    VALUES (
        v_service_identity_id, v_service_principal_id, 'service_worker',
        'service-worker:event-manager', 'event-manager-service',
        'event-manager-service@everyarrow.internal', 'event-manager-service',
        now(), now(), true, 'bootstrap:event_manager_service_worker'
    )
    ON CONFLICT (id) DO UPDATE
    SET principal_id = EXCLUDED.principal_id,
        provider = EXCLUDED.provider,
        provider_subject = EXCLUDED.provider_subject,
        email = EXCLUDED.email,
        username = EXCLUDED.username,
        source_reference = EXCLUDED.source_reference,
        updated_at = now(),
        is_active_row = true;

    IF v_service_hash IS NOT NULL THEN
        INSERT INTO app_security.principal_credential (
            id, principal_id, credential_type, credential_provider,
            credential_subject, name, key_prefix, key_hash, customer_id,
            created_at, updated_at, is_active_row, source_reference
        )
        VALUES (
            v_service_credential_id, v_service_principal_id, 'api_key',
            'app_security.principal_credential', 'event-manager-service',
            'Event Manager Service Worker', v_service_key_prefix, v_service_hash,
            v_customer_id, now(), now(), true,
            'bootstrap:event_manager_service_worker'
        )
        ON CONFLICT (id) DO UPDATE
        SET principal_id = EXCLUDED.principal_id,
            name = EXCLUDED.name,
            key_prefix = EXCLUDED.key_prefix,
            key_hash = EXCLUDED.key_hash,
            customer_id = EXCLUDED.customer_id,
            source_reference = EXCLUDED.source_reference,
            updated_at = now(),
            is_active_row = true;
    END IF;

    IF v_owner_email IS NOT NULL AND v_owner_subject IS NOT NULL THEN
        INSERT INTO app_security.principal (
            id, principal_type, display_name, home_customer_id, email,
            auth_provider, auth_provider_subject, created_at, updated_at,
            is_active_row, is_human, is_internal, source_reference
        )
        VALUES (
            v_owner_principal_id, 'human_user', v_owner_name, v_customer_id,
            v_owner_email, 'keycloak', v_owner_subject, now(), now(),
            true, true, false, 'bootstrap:installation_owner'
        )
        ON CONFLICT (id) DO UPDATE
        SET display_name = EXCLUDED.display_name,
            home_customer_id = EXCLUDED.home_customer_id,
            email = EXCLUDED.email,
            auth_provider = EXCLUDED.auth_provider,
            auth_provider_subject = EXCLUDED.auth_provider_subject,
            source_reference = EXCLUDED.source_reference,
            updated_at = now(),
            is_active_row = true;

        INSERT INTO app_security.principal_identity (
            id, principal_id, identity_type, provider, provider_subject,
            email, username, created_at, updated_at, is_active_row, source_reference
        )
        VALUES (
            v_owner_identity_id, v_owner_principal_id, 'keycloak_user',
            'keycloak', v_owner_subject, v_owner_email, v_owner_email,
            now(), now(), true, 'bootstrap:installation_owner'
        )
        ON CONFLICT (id) DO UPDATE
        SET principal_id = EXCLUDED.principal_id,
            provider = EXCLUDED.provider,
            provider_subject = EXCLUDED.provider_subject,
            email = EXCLUDED.email,
            username = EXCLUDED.username,
            source_reference = EXCLUDED.source_reference,
            updated_at = now(),
            is_active_row = true;
    END IF;

    INSERT INTO app_security.role (
        id, role_name, role_description, created_at, updated_at, is_active_row,
        scope, customer_id, role_template_id, is_system_role,
        is_assignable_in_ux, is_mutable_in_ux, role_origin, built_in_role_key
    )
    SELECT
        v_owner_role_id, 'Installation Owner',
        'Administrative access for this EveryArrow installation.',
        now(), now(), true, 'CUSTOMER', v_customer_id, template.id,
        true, false, false, 'BUILT_IN', template.template_key
    FROM app_security.role_template AS template
    WHERE template.template_key = 'INSTALLATION_OWNER'
    ON CONFLICT (id) DO UPDATE
    SET role_name = EXCLUDED.role_name,
        role_description = EXCLUDED.role_description,
        scope = EXCLUDED.scope,
        customer_id = EXCLUDED.customer_id,
        role_template_id = EXCLUDED.role_template_id,
        built_in_role_key = EXCLUDED.built_in_role_key,
        updated_at = now(),
        is_active_row = true;

    INSERT INTO app_security.role (
        id, role_name, role_description, created_at, updated_at, is_active_row,
        scope, customer_id, role_template_id, is_system_role,
        is_assignable_in_ux, is_mutable_in_ux, role_origin, built_in_role_key
    )
    SELECT
        v_billing_role_id, 'Billing Manager',
        'Read-only execution-credit status and usage access for the customer billing owner.',
        now(), now(), true, 'CUSTOMER', v_customer_id, template.id,
        true, true, false, 'BUILT_IN', template.template_key
    FROM app_security.role_template AS template
    WHERE template.template_key = 'BILLING_MANAGER'
    ON CONFLICT (id) DO UPDATE
    SET role_name = EXCLUDED.role_name,
        role_description = EXCLUDED.role_description,
        scope = EXCLUDED.scope,
        customer_id = EXCLUDED.customer_id,
        role_template_id = EXCLUDED.role_template_id,
        is_system_role = EXCLUDED.is_system_role,
        is_assignable_in_ux = EXCLUDED.is_assignable_in_ux,
        is_mutable_in_ux = EXCLUDED.is_mutable_in_ux,
        role_origin = EXCLUDED.role_origin,
        built_in_role_key = EXCLUDED.built_in_role_key,
        updated_at = now(),
        is_active_row = true;

    INSERT INTO app_security.role (
        id, role_name, role_description, created_at, updated_at, is_active_row,
        scope, customer_id, role_template_id, is_system_role,
        is_assignable_in_ux, is_mutable_in_ux, role_origin, built_in_role_key
    )
    SELECT
        v_service_role_id, 'Event Manager Service Worker',
        'Service worker access for platform runtime calls.',
        now(), now(), true, 'PRODUCT', v_customer_id, template.id,
        true, false, false, 'BUILT_IN', template.template_key
    FROM app_security.role_template AS template
    WHERE template.template_key = 'SERVICE_WORKER'
    ON CONFLICT (id) DO UPDATE
    SET role_name = EXCLUDED.role_name,
        role_description = EXCLUDED.role_description,
        role_template_id = EXCLUDED.role_template_id,
        updated_at = now(),
        is_active_row = true;

    INSERT INTO app_security.principal_role_assignment (
        id, principal_id, role_id, customer_id, scope_kind,
        created_at, updated_at, is_active_row, source_reference
    )
    VALUES (
        v_service_assignment_id, v_service_principal_id, v_service_role_id,
        v_customer_id, 'PRODUCT', now(), now(), true,
        'bootstrap:event_manager_service_worker'
    )
    ON CONFLICT (id) DO UPDATE
    SET principal_id = EXCLUDED.principal_id,
        role_id = EXCLUDED.role_id,
        customer_id = EXCLUDED.customer_id,
        updated_at = now(),
        is_active_row = true;

    IF v_owner_email IS NOT NULL AND v_owner_subject IS NOT NULL THEN
        INSERT INTO app_security.principal_role_assignment (
            id, principal_id, role_id, customer_id, scope_kind,
            created_at, updated_at, is_active_row, source_reference
        )
        VALUES (
            v_owner_assignment_id, v_owner_principal_id, v_owner_role_id,
            v_customer_id, 'CUSTOMER', now(), now(), true,
            'bootstrap:installation_owner'
        )
        ON CONFLICT (id) DO UPDATE
        SET principal_id = EXCLUDED.principal_id,
            role_id = EXCLUDED.role_id,
            customer_id = EXCLUDED.customer_id,
            scope_kind = EXCLUDED.scope_kind,
            source_reference = EXCLUDED.source_reference,
            updated_at = now(),
            is_active_row = true;

        INSERT INTO app_security.principal_role_assignment (
            id, principal_id, role_id, customer_id, scope_kind,
            created_at, updated_at, is_active_row, source_reference
        )
        VALUES (
            v_billing_assignment_id, v_owner_principal_id, v_billing_role_id,
            v_customer_id, 'CUSTOMER', now(), now(), true,
            'bootstrap:billing_manager'
        )
        ON CONFLICT (id) DO UPDATE
        SET principal_id = EXCLUDED.principal_id,
            role_id = EXCLUDED.role_id,
            customer_id = EXCLUDED.customer_id,
            scope_kind = EXCLUDED.scope_kind,
            source_reference = EXCLUDED.source_reference,
            updated_at = now(),
            is_active_row = true;
    END IF;

    INSERT INTO app_security.role_capability_mapping (
        id, role_id, customer_id, capability_id, source_secured_item,
        created_at, updated_at, is_active_row
    )
    SELECT
        gen_random_uuid(), v_billing_role_id, v_customer_id, capability.id,
        capability.capability_name, now(), now(), true
    FROM app_security.capability AS capability
    WHERE capability.is_active_row
      AND capability.capability_name IN (
          'event_manager.api.execution_credit_status',
          'event_manager.api.execution_usage_summary'
      )
      AND NOT EXISTS (
          SELECT 1
          FROM app_security.role_capability_mapping AS existing
          WHERE existing.role_id = v_billing_role_id
            AND existing.capability_id = capability.id
            AND existing.is_active_row
      );

    INSERT INTO app_security.role_capability_mapping (
        id, role_id, customer_id, capability_id, source_secured_item,
        created_at, updated_at, is_active_row
    )
    SELECT
        gen_random_uuid(), role_row.id, role_row.customer_id, capability.id,
        capability.capability_name, now(), now(), true
    FROM app_security.role AS role_row
    CROSS JOIN app_security.capability AS capability
    WHERE role_row.id IN (v_owner_role_id, v_service_role_id)
      AND (
          role_row.id = v_owner_role_id
          OR capability.capability_namespace IN (
              'security', 'app_security', 'console', 'connector',
              'event_manager', 'perch', 'service'
          )
      )
      AND NOT EXISTS (
          SELECT 1
          FROM app_security.role_capability_mapping AS existing
          WHERE existing.role_id = role_row.id
            AND existing.capability_id = capability.id
            AND existing.is_active_row
      );
END
$bootstrap$;

-- Local console shell: promote Connections to the first primary module and
-- keep secondary navigation only where it adds distinct pages.
UPDATE console.console_route
SET route_key = 'route.connections',
    route_path = '/connections',
    component_key = 'connections',
    page_title = 'Connections',
    updated_at = now()
WHERE id = 'aa6012dd-d14d-44b2-82aa-adcaccfeba87';

UPDATE console.zone_item
SET console_zone_id = '1f4ad9fe-47ef-450a-8892-cf634852eb01',
    parent_zone_item_id = NULL,
    zone_item_key = 'module.connections',
    item_kind = 'MODULE',
    display_name = 'CONNECTIONS',
    icon_key = 'LuCable',
    display_order = 10,
    layout_override = '{"hasNav2": false}'::jsonb,
    updated_at = now()
WHERE id = '17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc';

UPDATE console.zone_item
SET display_order = CASE id
        WHEN '9ecd8bbf-32dd-4545-b97f-93790f56f384' THEN 20
        WHEN '90436258-d3b9-49a8-9346-dc27d5d5a7be' THEN 30
        WHEN '9665a0c5-c7ae-4a00-b452-374f8d4cca13' THEN 40
        WHEN '7893db79-499d-48f9-8393-8a0f7d3b49c7' THEN 50
        WHEN 'f63e734c-d9b2-4f5f-93ac-88bc9584ba49' THEN 60
    END,
    layout_override = CASE
        WHEN id IN (
            '9ecd8bbf-32dd-4545-b97f-93790f56f384',
            '90436258-d3b9-49a8-9346-dc27d5d5a7be',
            '9665a0c5-c7ae-4a00-b452-374f8d4cca13',
            '7893db79-499d-48f9-8393-8a0f7d3b49c7',
            'f63e734c-d9b2-4f5f-93ac-88bc9584ba49'
        ) THEN '{"hasNav2": false}'::jsonb
        ELSE layout_override
    END,
    updated_at = now()
WHERE id IN (
    '9ecd8bbf-32dd-4545-b97f-93790f56f384',
    '90436258-d3b9-49a8-9346-dc27d5d5a7be',
    '9665a0c5-c7ae-4a00-b452-374f8d4cca13',
    '7893db79-499d-48f9-8393-8a0f7d3b49c7',
    'f63e734c-d9b2-4f5f-93ac-88bc9584ba49'
);

INSERT INTO console.console_route (
    id, console_id, route_key, route_path, component_key, page_title,
    capability_key, is_default, metadata, created_at, updated_at, is_active_row
) VALUES (
    '17421d91-7fb8-4d0d-a485-6bb4b6751af1',
    'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8',
    'route.security.user-roles', '/security/user-roles',
    'security.user-roles', 'User Roles',
    'everyarrow-platform.nav.security.users', false, '{}', now(), now(), true
);

INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, route_id, zone_item_key,
    item_kind, display_name, description, capability_key, icon_key,
    component_key, signal_key, align, display_order, is_auth_protected,
    onboarding_required, layout_override, metadata, created_at, updated_at,
    is_active_row
) VALUES (
    '5d83274c-33ea-47d3-844d-650234475d74',
    'b7ab3b90-ab05-4c44-9157-e4ea982e1bc1',
    '7893db79-499d-48f9-8393-8a0f7d3b49c7',
    '17421d91-7fb8-4d0d-a485-6bb4b6751af1',
    'nav2.security.user-roles', 'ROUTE', 'User Roles', NULL,
    'everyarrow-platform.nav.security.users', 'LuUserCog', NULL, NULL, NULL,
    30, true, false, '{}', '{}', now(), now(), true
);

INSERT INTO console.zone_item_capability_requirement (
    id, zone_item_id, capability_key, requirement_kind,
    authorization_effect, is_required, metadata, created_at, updated_at,
    is_active_row
) VALUES (
    '335ca4eb-a22f-4162-a274-843bdf7b4ba6',
    '5d83274c-33ea-47d3-844d-650234475d74',
    'everyarrow-platform.nav.security.users', 'DISPLAY', 'SHOW', true,
    '{}', now(), now(), true
);

UPDATE console.zone_item
SET display_order = 40
WHERE id = '48153477-c320-4439-bcbd-762494eb2a95';

UPDATE console.zone_item
SET display_order = 50
WHERE id = 'ee7a4006-e5c8-419b-b45f-d8837e574ef6';

-- Perch instrumentation creates units as calls are observed. Local units use
-- this environment through the DDL default so dashboard queries can resolve
-- the plugin-generated executions.
INSERT INTO perch.environment (id, name) VALUES (1, 'local');

-- Global toolbar components are rendered for every authenticated console user.
-- Keep their legacy numeric template identifiers populated for UI clients that
-- dispatch toolbar components by template type.
UPDATE console.zone_item
SET template_type = CASE component_key
        WHEN 'application-select' THEN 4
        WHEN 'notification-dropdown' THEN 14
        WHEN 'user-dropdown' THEN 16
    END,
    updated_at = now()
WHERE component_key IN (
    'application-select',
    'notification-dropdown',
    'user-dropdown'
);

-- Every authenticated customer begins with one non-archivable workspace.
SELECT event_manager.project_resolve_default(
    json_build_object('customer_id', customer.id)
)
FROM app_security.customer AS customer
WHERE customer.is_active_row;

-- Projects owns its action toolbar in the database. The Console listens to
-- these stable signals and keeps project mutation behavior in ProjectList.
INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, route_id, zone_item_key,
    item_kind, display_name, description, capability_key, icon_key,
    component_key, template_type, signal_key, align, display_order,
    is_auth_protected, onboarding_required, layout_override, metadata,
    created_at, updated_at, is_active_row
) VALUES
    (
        '13700000-0000-4000-8000-000000000001',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'd65f95e9-27c7-4db8-b4db-133000000001', NULL,
        'toolbar.projects.create', 'TOOLBAR_ACTION', 'Create',
        'Create a project workspace.', NULL, 'LuPlus', 'grid-button', 3,
        'onProjectsCreate', 'LEFT', 10, true, false, '{}', '{}',
        now(), now(), true
    ),
    (
        '13700000-0000-4000-8000-000000000002',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'd65f95e9-27c7-4db8-b4db-133000000001', NULL,
        'toolbar.projects.archive', 'TOOLBAR_ACTION', 'Archive',
        'Archive the current non-default project.', NULL, 'LuArchive',
        'grid-button', 3, 'onProjectsArchive', 'LEFT', 20, true, false,
        '{}', '{}', now(), now(), true
    );

UPDATE console.zone_item
SET is_active_row = false,
    updated_at = now()
WHERE parent_zone_item_id = 'd65f95e9-27c7-4db8-b4db-133000000001'
  AND zone_item_key = 'toolbar.projects.refresh';


COMMIT;
