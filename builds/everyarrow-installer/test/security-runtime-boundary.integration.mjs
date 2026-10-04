// Isolated PostgreSQL/WASM. Uses the real schema, functions and runtime privilege policy.
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { before, after, beforeEach, afterEach, test } from 'node:test';
import assert from 'node:assert/strict';
if (!process.env.EA_PGLITE_MODULE) throw new Error('Set EA_PGLITE_MODULE to the installed PGlite dist/index.js');
const { PGlite } = await import(pathToFileURL(process.env.EA_PGLITE_MODULE).href);
const db = new PGlite();
const seed = async name => (await readFile(new URL('../seed-sql/'+name, import.meta.url),'utf8')).replace(/^\\.*$/gm,'');
const id = n => `00000000-0000-4000-8000-${n.toString(16).padStart(12,'0')}`;
const call = (name, params=[]) => db.query(`SELECT * FROM platform_runtime.${name}(${params.map((_,i)=>'$'+(i+1)+'::text').join(',')})`, params);
before(async()=>{
  await db.exec(await seed('00_everyarrow_ddl.sql'));
  await db.exec(await seed('10_everyarrow_functions.sql'));
  await db.exec(await seed('30_everyarrow_privileges.sql'));
  await db.exec(await seed('86_impersonation_sessions.sql'));
  await db.exec('SET check_function_bodies=true');
  await db.exec(await seed('87_security_runtime_boundary.sql'));
  await db.exec(`
    INSERT INTO app_security.principal(id,display_name,is_active_row,is_human,auth_provider_subject) VALUES
      ('${id(1)}','Administrator',true,true,'fixture-admin'),('${id(2)}','Target',true,true,'fixture-target');
    INSERT INTO app_security.customer(id,principal_id,is_active_row) VALUES('${id(3)}','${id(1)}',true);
    UPDATE app_security.principal SET home_customer_id='${id(3)}';
    INSERT INTO console.console(id,slug,is_active_row) VALUES('${id(4)}','fixture',true),('${id(40)}','foreign',true);
    INSERT INTO console.console_zone(id,console_id,zone_kind,is_active_row) VALUES
      ('${id(5)}','${id(4)}','NAV_LEVEL_1',true),('${id(6)}','${id(4)}','NAV_LEVEL_2',true),('${id(7)}','${id(4)}','TOOLBAR',true),
      ('${id(41)}','${id(40)}','NAV_LEVEL_1',true);
    INSERT INTO console.zone_item(id,console_zone_id,zone_item_key,item_kind,display_name,is_auth_protected,is_active_row,metadata) VALUES
      ('${id(8)}','${id(5)}','fixture.group','NAVIGATION_GROUP','Group',true,true,'{"surfaces":["everyarrow-internal"]}'),
      ('${id(9)}','${id(7)}','fixture.action','TOOLBAR_ACTION','Action',true,true,'{}'),
      ('${id(42)}','${id(41)}','foreign.group','NAVIGATION_GROUP','Foreign',true,true,'{}');
    INSERT INTO console.zone_item_capability_requirement(id,zone_item_id,capability_key,is_required,is_active_row)
      VALUES('${id(10)}','${id(8)}','fixture.denied',true,true);
    INSERT INTO event_manager.project(id,customer_id,name) VALUES('${id(11)}','${id(3)}','Project');
  `);
});
after(()=>db.close());
beforeEach(()=>db.exec('BEGIN; SET LOCAL ROLE ea_runtime'));
afterEach(()=>db.exec('ROLLBACK'));

test('runtime cannot read or modify the protected tables directly',async()=>{
  for(const sql of ['SELECT * FROM console.zone_item','SELECT * FROM app_security.impersonation_session','DELETE FROM app_security.impersonation_audit']) {
    await db.exec('SAVEPOINT denied');
    await assert.rejects(db.exec(sql),/permission denied/);
    await db.exec('ROLLBACK TO SAVEPOINT denied');
  }
});
test('runtime reads identity, scope, Console and inventory through fixed functions',async()=>{
  assert.equal((await call('impersonation_actor',['fixture-admin'])).rows[0].id,id(1));
  assert.equal((await call('security_inventory_scope',[id(2),id(4),id(11),id(11)])).rows.length,1);
  assert.equal((await call('security_inspection_principal',[id(2),id(3)])).rows.length,1);
  assert.equal((await call('console_record',[id(4)])).rows.length,1);
  assert.equal((await call('console_navigation_items',[id(4)])).rows[0].console_navigation_items.length,2);
  const params={objectClass:'console-zone-item',consoleId:id(4),customerId:id(3),projectId:null,search:'',protection:'all',offset:0,limit:25,runtime:[]};
  assert.equal((await call('security_inventory',[JSON.stringify(params)])).rows[0].security_inventory.rows.length,2);
  const grants={principalId:id(2),customerId:id(3),consoleId:id(4),projectId:null};
  assert.deepEqual((await call('security_effective_capabilities',[JSON.stringify(grants)])).rows[0].security_effective_capabilities,[]);
});
test('delegated menu projection hides denied items for the target principal',async()=>{
  const zones=(await call('console_zones',[id(2),id(3),null,id(4),id(4),id(4)])).rows[0].console_zones;
  const ids=zones.flatMap(z=>z.console_zone_objects.map(i=>i.id));
  assert.ok(!ids.includes(id(8)));
  assert.ok(ids.includes(id(9)));
});
test('session start, lock, replay detection, audit and completion work as runtime',async()=>{
  await call('impersonation_insert',[id(20),id(1),id(2),id(3),'synthetic-binding']);
  assert.equal((await call('impersonation_session',[id(1)])).rows[0].subject_id,id(2));
  await call('impersonation_audit',[id(21),id(20),id(1),id(2),'fixture.operation',id(22),null,'DISPATCHED']);
  assert.equal((await call('impersonation_replay',[id(20),id(22)])).rows.length,1);
  await call('impersonation_complete',[id(23),'SUCCEEDED',id(21)]);
  await call('impersonation_end',[id(20)]);
  assert.equal((await call('impersonation_session',[id(1)])).rows.length,0);
  await db.exec('RESET ROLE');
  assert.deepEqual((await db.query('SELECT outcome FROM app_security.impersonation_audit ORDER BY recorded_at')).rows.map(r=>r.outcome),['DISPATCHED','SUCCEEDED']);
});
test('authoring preserves surface and requirement metadata for root, nested and toolbar items',async()=>{
  for(const [n,source,zone,parent]of [[30,8,5,null],[31,8,6,8],[32,9,7,8]]) {
    await call('zone_item_create',[id(n),id(4),JSON.stringify({source_item_id:id(source),console_zone_id:id(zone),parent_id:parent?id(parent):null})]);
    await call('zone_item_update',['New item',null,'LuSettings','1','preserve','preserve',id(n)]);
    assert.equal((await call('zone_item_lock',[id(n),id(4)])).rows.length,1);
  }
  assert.equal((await call('zone_item_snapshot',[id(4),id(30)])).rows[0].zone_item_snapshot.requirements[0].capability_key,'fixture.denied');
  await db.exec('RESET ROLE');
  assert.deepEqual((await db.query('SELECT metadata FROM console.zone_item WHERE id=$1',[id(30)])).rows[0].metadata,{surfaces:['everyarrow-internal']});
});
test('creation rejects foreign parents, reused identities, invalid families and cycles',async()=>{
  for(const [item,source,zone,parent]of [[30,8,6,42],[8,8,5,null],[30,9,6,8],[30,8,6,30]]) {
    await db.exec('SAVEPOINT invalid');
    await assert.rejects(call('zone_item_create',[id(item),id(4),JSON.stringify({source_item_id:id(source),console_zone_id:id(zone),parent_id:parent?id(parent):null})]));
    await db.exec('ROLLBACK TO SAVEPOINT invalid');
  }
});
test('ordinary/demo roles cannot execute internal routines; routines cannot be JSON-discovered',async()=>{
  await db.exec('SET LOCAL ROLE ea_demo_runtime; SAVEPOINT denied');
  await assert.rejects(call('impersonation_actor',['fixture-admin']),/permission denied/);
  await db.exec('ROLLBACK TO SAVEPOINT denied; RESET ROLE');
  const rows=(await db.query(`SELECT p.proname FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
    WHERE n.nspname='platform_runtime' AND (NOT p.prosecdef OR p.proconfig IS NULL OR
      (p.pronargs=1 AND p.proargtypes[0] IN ('json'::regtype,'jsonb'::regtype)))`)).rows;
  assert.deepEqual(rows,[]);
});
test('completion cannot silently succeed without its admission audit',async()=>{
  await assert.rejects(call('impersonation_complete',[id(30),'SUCCEEDED',id(31)]),/Admission audit unavailable/);
});
test('creation rejects unsafe routes and corrupt or foreign ancestry',async()=>{
  await db.exec(`RESET ROLE;
    INSERT INTO console.console_route(id,console_id,route_path,is_active_row) VALUES('${id(50)}','${id(4)}','https://outside.invalid',true);
    UPDATE console.zone_item SET route_id='${id(50)}' WHERE id='${id(8)}'; SET LOCAL ROLE ea_runtime; SAVEPOINT invalid`);
  const create=()=>call('zone_item_create',[id(30),id(4),JSON.stringify({source_item_id:id(8),console_zone_id:id(6),parent_id:id(8)})]);
  await assert.rejects(create(),/unsafe/);
  await db.exec(`ROLLBACK TO SAVEPOINT invalid; RESET ROLE; UPDATE console.zone_item SET route_id=NULL,parent_zone_item_id=id WHERE id='${id(8)}'; SET LOCAL ROLE ea_runtime; SAVEPOINT cycle`);
  await assert.rejects(create(),/ancestry/);
  await db.exec(`ROLLBACK TO SAVEPOINT cycle; RESET ROLE; UPDATE console.zone_item SET parent_zone_item_id='${id(42)}' WHERE id='${id(8)}'; SET LOCAL ROLE ea_runtime`);
  await assert.rejects(create(),/ancestry/);
});
test('boundary migration can be reapplied without weakening runtime isolation',async()=>{
  await db.exec('RESET ROLE; ROLLBACK');
  await db.exec(await seed('87_security_runtime_boundary.sql'));
  await db.exec('BEGIN; SET LOCAL ROLE ea_runtime; SAVEPOINT denied');
  await assert.rejects(db.exec('SELECT * FROM app_security.impersonation_audit'),/permission denied/);
  await db.exec('ROLLBACK TO SAVEPOINT denied');
  assert.equal((await call('impersonation_actor',['fixture-admin'])).rows.length,1);
});
