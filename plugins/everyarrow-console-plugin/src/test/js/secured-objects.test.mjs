// In-process PostgreSQL/WASM only. Never connects to a live database or starts a service.
// EA_PGLITE_MODULE must point to @electric-sql/pglite/dist/index.js (tested with 0.5.8).
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { before, after, beforeEach, afterEach, test } from 'node:test';
import assert from 'node:assert/strict';

if (!process.env.EA_PGLITE_MODULE) throw new Error('Set EA_PGLITE_MODULE to the installed PGlite module path');
const { PGlite } = await import(pathToFileURL(process.env.EA_PGLITE_MODULE).href);
const db = new PGlite();
const root = new URL('../../../../../', import.meta.url);
const ddl = await readFile(new URL('builds/everyarrow-installer/seed-sql/00_everyarrow_ddl.sql', root), 'utf8');
const functions = await readFile(new URL('builds/everyarrow-installer/seed-sql/10_everyarrow_functions.sql', root), 'utf8');
const boundary = await readFile(new URL('builds/everyarrow-installer/seed-sql/87_security_runtime_boundary.sql',root),'utf8');
function routineBody(name) {
  const start=boundary.indexOf('CREATE OR REPLACE FUNCTION platform_runtime.'+name+'(');
  const body=boundary.indexOf('AS $routine$',start)+'AS $routine$'.length;
  return boundary.slice(body,boundary.indexOf('$routine$;',body));
}
const sql=routineBody('security_inventory');
const actorSql=routineBody('security_inventory_scope');
const id = (n) => `00000000-0000-4000-8000-${n.toString(16).padStart(12, '0')}`;
const request = (changes = {}) => ({ objectClass: 'console-zone-item', consoleId: id(1), customerId: id(2), projectId: null,
  search: '', protection: 'all', offset: 0, limit: 25, runtime: [], ...changes });
const inspect = async (changes) => (await db.query(sql, [JSON.stringify(request(changes))])).rows[0].jsonb_build_object;

before(async () => {
  await db.exec('CREATE SCHEMA console; CREATE SCHEMA app_security; CREATE SCHEMA event_manager;');
  for (const name of ['console.console', 'console.console_zone', 'console.console_route', 'console.zone_item',
    'console.zone_item_capability_requirement', 'app_security.role', 'app_security.capability',
    'app_security.role_capability_mapping', 'app_security.principal_role_assignment',
    'event_manager.project', 'event_manager.project_endpoint', 'event_manager.registry_functions']) {
    const start = ddl.indexOf(`CREATE TABLE ${name} (`);
    assert.ok(start >= 0, name);
    await db.exec(ddl.slice(start, ddl.indexOf('\n);', start) + 3));
  }
  // DDL keys are separately emitted by pg_dump. Needed for idempotent metadata inserts.
  for (const name of ['console.console_route', 'console.zone_item', 'console.zone_item_capability_requirement']) {
    await db.exec(`ALTER TABLE ${name} ADD PRIMARY KEY(id)`);
  }
  for (const name of ['runtime_capability_name', 'capability_namespace']) {
    const start = functions.indexOf(`CREATE FUNCTION app_security.${name}(`);
    await db.exec(functions.slice(start, functions.indexOf('$$;', start) + 3));
  }
  await db.exec(`CREATE TABLE app_security.active_principal(principal_id uuid, customer_id uuid);
    CREATE TABLE app_security.customer(id uuid, is_active_row boolean);
    INSERT INTO app_security.customer VALUES('${id(2)}',true),('${id(20)}',true);
    INSERT INTO app_security.active_principal VALUES('${id(3)}','${id(2)}');
    INSERT INTO console.console(id,is_active_row) VALUES('${id(1)}',true),('${id(10)}',true);
    INSERT INTO console.console_zone(id,console_id,zone_kind,is_active_row) VALUES
      ('${id(4)}','${id(1)}','NAV_LEVEL_1',true),('${id(40)}','${id(10)}','NAV_LEVEL_1',true);
    INSERT INTO console.zone_item(id,console_zone_id,zone_item_key,display_name,is_auth_protected,is_active_row) VALUES
      ('${id(5)}','${id(4)}','no-requirement','Authenticated item',true,true),
      ('${id(6)}','${id(4)}','public','Public item',false,true),
      ('${id(7)}','${id(4)}','protected','Missing catalog item',true,true),
      ('${id(50)}','${id(40)}','foreign','Other Console',false,true);
    INSERT INTO console.zone_item_capability_requirement(id,zone_item_id,capability_key,is_required,is_active_row)
      VALUES('${id(8)}','${id(7)}','unseeded.permission',true,true);
    INSERT INTO event_manager.project(id,customer_id,name) VALUES
      ('${id(9)}','${id(2)}','Current project'),('${id(90)}','${id(20)}','Foreign project'),('${id(91)}','${id(2)}','Other project');
    INSERT INTO event_manager.project_endpoint(id,project_id,service_type) VALUES
      ('${id(11)}','${id(9)}','event.owned'),('${id(12)}','${id(90)}','event.foreign'),('${id(13)}','${id(91)}','event.other');
    INSERT INTO event_manager.registry_functions(service_type,database_name,schema_name,table_name,function_name,function_type,source)
      SELECT name,'fixture','fixture','fixture','fixture','db_function','plugin:fixture' FROM
      unnest(ARRAY['event.shared','event.owned','event.foreign','event.other','event.unloaded']) name;
    INSERT INTO app_security.role(id,role_name,customer_id,scope,is_active_row) VALUES
      ('${id(14)}','Local role','${id(2)}','CUSTOMER',true),('${id(15)}','Foreign role','${id(20)}','CUSTOMER',true);
    INSERT INTO app_security.capability(id,capability_name,console_id,is_active_row) VALUES('${id(16)}','unseeded.permission','${id(1)}',true);
    INSERT INTO app_security.role_capability_mapping(id,role_id,customer_id,capability_id,is_active_row) VALUES
      ('${id(17)}','${id(14)}','${id(2)}','${id(16)}',true),('${id(18)}','${id(15)}','${id(20)}','${id(16)}',true);`);
});
after(async () => db.close());
beforeEach(async () => db.exec('BEGIN'));
afterEach(async () => db.exec('ROLLBACK'));

test('actual zone items include public and authenticated objects with no requirements', async () => {
  const page = await inspect();
  assert.equal(page.rows.length, 3);
  assert.deepEqual(page.rows.find((row) => row.id === id(5)).requirements, []);
  assert.equal(page.rows.find((row) => row.id === id(5)).protectionMode, 'authenticated');
  assert.equal(page.rows.find((row) => row.id === id(6)).protectionMode, 'public');
  assert.equal(page.rows.find((row) => row.id === id(7)).protectionMode, 'capability');
});
test('missing capability rows remain inspectable and never turn the item public', async () => {
  await db.exec('DELETE FROM app_security.capability');
  const row = (await inspect()).rows.find((item) => item.id === id(7));
  assert.equal(row.requirements[0].catalogMatch, false);
  assert.equal(row.protectionMode, 'capability');
});
test('a malformed required key is unresolved rather than authenticated or public', async () => {
  await db.exec(`UPDATE console.zone_item_capability_requirement SET capability_key=NULL WHERE id='${id(8)}'`);
  assert.equal((await inspect()).rows.find((row) => row.id === id(7)).protectionMode, 'unresolved');
});
test('isolates Console items and associated role grants by customer and console', async () => {
  const page = await inspect();
  assert.ok(!page.rows.some((row) => row.name === 'Other Console'));
  assert.deepEqual(page.rows.find((row) => row.id === id(7)).roleGrants.map((grant) => grant.roleName), ['Local role']);
  assert.equal((await inspect({ customerId: id(20) })).rows.find((row) => row.id === id(7)).roleGrants[0].roleName, 'Foreign role');
});
test('registry inventory uses registered identities and excludes other customer/project endpoints', async () => {
  const runtime = ['event.shared', 'event.owned', 'event.foreign', 'event.other', 'event.runtime-only'].map((name) =>
    ({ id: name, source: 'plugin:fixture', target: name, protection: name === 'event.shared' ? 'public' : 'capability' }));
  const page = await inspect({ objectClass: 'registered-event', projectId: id(9), runtime });
  assert.deepEqual(page.rows.map((row) => row.id), ['event.owned', 'event.runtime-only', 'event.shared', 'event.unloaded']);
  assert.equal(page.rows.find((row) => row.id === 'event.unloaded').protectionMode, 'unresolved');
  assert.equal(page.rows.find((row) => row.id === 'event.owned').requirements[0].origin, 'implicit-service-target');
});
test('runtime and persisted tenant declarations cannot expose another tenant', async () => {
  await db.exec(`UPDATE event_manager.registry_functions SET annotations='{"secured":{"customerId":"${id(20)}"}}' WHERE service_type='event.shared'`);
  const page = await inspect({ objectClass: 'registered-event', runtime: [
    { id: 'event.shared', source: 'plugin:fixture', target: 'event.shared', protection: 'public' },
    { id: 'event.foreign-runtime', source: 'plugin:fixture', target: 'event.foreign-runtime', protection: 'public', customerId: id(20) },
    { id: 'event.wrong-console', source: 'plugin:fixture', protection: 'public', consoleId: id(10) },
  ] });
  assert.ok(!page.rows.some((row) => ['event.shared', 'event.foreign-runtime', 'event.wrong-console'].includes(row.id)));
});
test('scope identity query denies unknown actors and foreign or inactive projects', async () => {
  assert.equal((await db.query(actorSql, [id(3),id(1),id(9),id(9)])).rows.length, 1);
  for (const args of [[id(99),id(1),null,null], [id(3),id(1),id(90),id(90)], [id(3),id(99),null,null]]) {
    assert.equal((await db.query(actorSql, args)).rows.length, 0);
  }
  await db.exec(`UPDATE event_manager.project SET status='ARCHIVED' WHERE id='${id(9)}'`);
  assert.equal((await db.query(actorSql, [id(3),id(1),id(9),id(9)])).rows.length, 0);
});
test('search, protection filtering and pagination are server-side and bounded', async () => {
  const first = await inspect({ limit: 1 });
  const second = await inspect({ limit: 1, offset: 1 });
  assert.equal(first.hasMore, true); assert.notEqual(first.rows[0].id, second.rows[0].id);
  assert.equal((await inspect({ search: 'Missing catalog', protection: 'capability' })).rows.length, 1);
  assert.equal((await inspect({ search: "' OR true --" })).rows.length, 0);
});
test('nested requirements are capped and truncation is explicit', async () => {
  await db.exec(`INSERT INTO console.zone_item_capability_requirement(id,zone_item_id,capability_key,is_required,is_active_row)
    SELECT gen_random_uuid(),'${id(7)}','fixture.' || n,true,true FROM generate_series(1,110) n`);
  const row = (await inspect()).rows.find((item) => item.id === id(7));
  assert.equal(row.requirements.length, 100); assert.equal(row.requirementsTruncated, true);
});
test('project grant inspection includes matching project and inherited customer assignments', async () => {
  assert.equal((await inspect({ projectId: id(9) })).rows.find((row) => row.id === id(7)).roleGrants.length, 0);
  await db.exec(`INSERT INTO app_security.principal_role_assignment(id,role_id,customer_id,scope_kind,project_id,is_active_row)
    VALUES('${id(25)}','${id(14)}','${id(2)}','PROJECT','${id(9)}',true)`);
  assert.equal((await inspect({ projectId: id(9) })).rows.find((row) => row.id === id(7)).roleGrants.length, 1);
  await db.exec(`UPDATE app_security.principal_role_assignment SET scope_kind='CUSTOMER',project_id=NULL WHERE id='${id(25)}'`);
  assert.equal((await inspect({ projectId: id(9) })).rows.find((row) => row.id === id(7)).roleGrants.length, 1);
});
test('navigation migration is repeatable and changes no capability grants', async () => {
  await db.exec(`UPDATE console.zone_item SET zone_item_key='nav2.security.applications' WHERE id='${id(5)}'`);
  const migration = (await readFile(new URL('builds/everyarrow-installer/seed-sql/85_secured_objects_navigation.sql', root), 'utf8'))
    .replace(/^BEGIN;$/m,'').replace(/^COMMIT;$/m,'');
  await db.exec(migration); await db.exec(migration);
  assert.equal((await db.query("SELECT count(*)::int AS count FROM console.zone_item WHERE zone_item_key='nav2.security.secured-objects'")).rows[0].count, 1);
  assert.equal((await db.query('SELECT count(*)::int AS count FROM app_security.role_capability_mapping')).rows[0].count, 2);
  assert.equal((await db.query('SELECT count(*)::int AS count FROM app_security.capability')).rows[0].count, 1);
});

// Exercise the SQL used by the authoring service against the same canonical tables.
const snapshotSql=routineBody('zone_item_snapshot');
const updateSql=routineBody('zone_item_update');
const insertSql=routineBody('zone_requirement_insert');
const snapshot = async () => (await db.query(snapshotSql,[id(1),id(5)])).rows[0].jsonb_build_object;
test('editor snapshot revision detects concurrent item and requirement edits', async () => {
  const initial = await snapshot();
  await db.query(updateSql,['Changed',null,'icon',1,'preserve','preserve',id(5)]);
  const changed = await snapshot();
  assert.notEqual(initial.revision, changed.revision);
  await db.query(insertSql,[id(100),id(5),'unseeded.permission']);
  assert.notEqual(changed.revision, (await snapshot()).revision);
});
test('editor preserve keeps unconfigured policy and explicit mode reaches inventory',async()=>{
  await db.query(updateSql,['Preserved',null,'icon',1,'preserve','preserve',id(5)]);
  assert.equal((await inspect()).rows.find(row=>row.id===id(5)).protectionMode,'authenticated');
  await db.query(updateSql,['Protected',null,'icon',1,'capability','capability',id(5)]);
  await db.query(insertSql,[id(100),id(5),'unseeded.permission']);
  const secured=(await inspect()).rows.find(row=>row.id===id(5));
  assert.equal(secured.protectionMode,'capability');
  assert.equal(secured.requirements[0].key,'unseeded.permission');
});
test('failed requirement insert rolls back item and policy changes',async()=>{
  const initial=await snapshot();
  await db.exec('SAVEPOINT editor_save');
  await db.query(updateSql,['Never committed',null,'icon',1,'public','public',id(5)]);
  await assert.rejects(db.query(insertSql,[id(8),id(5),'unseeded.permission']));
  await db.exec('ROLLBACK TO SAVEPOINT editor_save');
  assert.deepEqual(await snapshot(),initial);
});
test('editor ownership query rejects a foreign console item',async()=>{
  const query=routineBody('zone_item_lock');
  assert.equal((await db.query(query,[id(50),id(1)])).rows.length,0);
  assert.equal((await db.query(query,[id(5),id(1)])).rows.length,1);
});


test('registered event details retain policy provenance and supported authoring owner', async()=>{
  await db.query('INSERT INTO event_manager.project_endpoint(id,project_id,service_type) VALUES($1,$2,$3)',[id(200),id(9),'foundry.fixture.public.inspect']);
  const page=await inspect({objectClass:'registered-event',runtime:[{
    id:'foundry.fixture.public.inspect',source:'plugin:foundry',target:'foundry.fixture.public.inspect',
    protection:'capability',basis:'Protected by default; SAFE evaluates declared scope.',projectId:id(9),customerId:id(2)
  },{id:'event.authored',source:'plugin:fixture',target:'event.authored',protection:'public',basis:'Explicit public declaration.'}]});
  const generated=page.rows.find(row=>row.id==='foundry.fixture.public.inspect');
  assert.equal(generated.scope,'project');
  assert.equal(generated.details['Declared customer'],id(2));
  assert.match(generated.details['Public authoring'],/Unsupported/);
  assert.match(generated.protectionBasis,/Protected by default/);
  const authored=page.rows.find(row=>row.id==='event.authored');
  assert.equal(authored.protectionMode,'public');
  assert.match(authored.details['Authoring owner'],/Source registry/);
});

test('canonical SAFE denies missing identity, insufficient grants and wrong declared scope',async()=>{
  // Identity and effective-grant fixtures isolate the actual final SAFE function; no live identity provider.
  await db.exec(`ALTER TABLE app_security.customer ADD COLUMN principal_id uuid;
    CREATE TABLE app_security.active_everyarrow_admin_assignment(principal_id uuid);
    CREATE TABLE app_security.effective_principal_capability(principal_id uuid,scope_kind text,project_id uuid,
      customer_id uuid,console_id uuid,capability_name text,source_secured_item text);
    CREATE FUNCTION app_security.resolve_principal(p json) RETURNS json LANGUAGE sql AS $$
      SELECT json_build_object('principal_id',principal_id,'customer_id',customer_id)
      FROM app_security.active_principal WHERE principal_id=NULLIF(p->>'principal_id','')::uuid
    $$;`);
  const start=functions.lastIndexOf('CREATE OR REPLACE FUNCTION app_security.authorize_service_call(');
  assert.ok(start>=0);
  await db.exec(functions.slice(start,functions.indexOf('$function$;',start)+11));
  const authorize=async(changes={})=>(await db.query('SELECT app_security.authorize_service_call($1::json) decision',[JSON.stringify({
    service_type:'foundry.fixture.inspect',secured_item:'foundry.fixture.inspect',console_id:id(1),project_id:id(9),customer_id_hint:id(2),credential:{principal_id:id(3)},...changes
  })])).rows[0].decision;
  assert.equal((await authorize({credential:{}})).authorized,false);
  assert.equal((await authorize()).authorized,false);
  await db.query('INSERT INTO app_security.effective_principal_capability VALUES($1,\'PROJECT\',$2,$3,NULL,$4,NULL)',[id(3),id(9),id(2),'foundry.fixture.inspect']);
  assert.equal((await authorize()).authorized,true);
  assert.equal((await authorize({project_id:id(91)})).authorized,false);
  assert.equal((await authorize({customer_id_hint:id(20)})).authorized,false);
  assert.equal((await authorize({secured_item:'other.operation',service_type:'other.operation'})).authorized,false);
  await db.query("UPDATE event_manager.project SET status='ARCHIVED' WHERE id=$1",[id(9)]);
  assert.equal((await authorize()).authorized,false);
});


test('effective inspection uses the canonical view and separates inherited and project sources',async()=>{
  await db.exec(`CREATE TABLE app_security.active_principal_role(assignment_id uuid,principal_id uuid,role_id uuid,
    customer_id uuid,console_id uuid,scope_kind text,resource_namespace text,role_name text,template_key text,project_id uuid);`);
  const start=ddl.indexOf('CREATE VIEW app_security.effective_principal_capability AS');
  await db.exec(ddl.slice(start,ddl.indexOf(';',start)+1));
  for(const [assignment,scope,project,customer,principal] of [[301,'CUSTOMER',null,2,3],[302,'PROJECT',9,2,3],[303,'PROJECT',91,2,3],[304,'PROJECT',90,20,3],[305,'CUSTOMER',null,2,99]]){
    await db.query('INSERT INTO app_security.active_principal_role VALUES($1,$2,$3,$4,NULL,$5,NULL,$6,NULL,$7)',[id(assignment),id(principal),id(14),id(customer),scope,'Local role',project?id(project):null]);
  }
  const query=routineBody('security_effective_capabilities');
  const read=async(projectId)=>(await db.query(query,[JSON.stringify({principalId:id(3),customerId:id(2),consoleId:id(1),projectId})])).rows[0].coalesce;
  assert.deepEqual((await read(null)).map(row=>row.assignment_id),[id(301)]);
  assert.deepEqual((await read(id(9))).map(row=>row.assignment_id),[id(301),id(302)]);
  assert.deepEqual((await read(id(91))).map(row=>row.assignment_id),[id(301),id(303)]);
  await db.query("UPDATE event_manager.project SET status='ARCHIVED' WHERE id=$1",[id(9)]);
  assert.deepEqual((await read(id(9))).map(row=>row.assignment_id),[id(301)]);
  await db.query('UPDATE app_security.role SET customer_id=$1 WHERE id=$2',[id(20),id(14)]);
  assert.equal((await read(null)).length,0);
  await db.query("INSERT INTO app_security.role(id,role_name,scope,is_active_row) VALUES($1,'Platform role','PLATFORM',true)",[id(306)]);
  await db.query('INSERT INTO app_security.role_capability_mapping(id,role_id,capability_id,is_active_row) VALUES($1,$2,$3,true)',[id(307),id(306),id(16)]);
  await db.query("INSERT INTO app_security.active_principal_role(assignment_id,principal_id,role_id,scope_kind,role_name) VALUES($1,$2,$3,'PLATFORM','Platform role')",[id(308),id(3),id(306)]);
  assert.equal((await read(null))[0].scope_kind,'PLATFORM');
  assert.equal((await read(id(91)))[0].project_id,null);
  await db.query('UPDATE app_security.capability SET console_id=$1 WHERE id=$2',[id(10),id(16)]);
  assert.equal((await read(id(91))).length,0);
});

test('effective inspection target identity must be active in the authorized customer',async()=>{
 const query=routineBody('security_inspection_principal');
 assert.equal((await db.query(query,[id(3),id(2)])).rows.length,1);
 assert.equal((await db.query(query,[id(3),id(20)])).rows.length,0);
 assert.equal((await db.query(query,[id(99),id(2)])).rows.length,0);
});
