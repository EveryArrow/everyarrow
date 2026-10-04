// In-process PostgreSQL/WASM only; no live database, network or services.
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { before, after, beforeEach, test } from 'node:test';
import assert from 'node:assert/strict';

if (!process.env.EA_PGLITE_MODULE) throw new Error('Set EA_PGLITE_MODULE to the installed PGlite module');
const { PGlite } = await import(pathToFileURL(process.env.EA_PGLITE_MODULE).href);
const db = new PGlite();
const root = new URL('../../../../', import.meta.url);
const seed = await readFile(new URL('builds/everyarrow-installer/seed-sql/86_impersonation_sessions.sql', root), 'utf8');
const id = n => `00000000-0000-4000-8000-${n.toString(16).padStart(12,'0')}`;
const create = (session=4, subject=2) => db.query(`INSERT INTO app_security.impersonation_session
 (id,administrator_id,effective_principal_id,customer_id,credential_binding) VALUES($1,$2,$3,$4,'synthetic-binding')`,[id(session),id(1),id(subject),id(3)]);

before(async()=>{
  await db.exec(`CREATE SCHEMA app_security;
    CREATE TABLE app_security.principal(id uuid PRIMARY KEY);
    CREATE TABLE app_security.customer(id uuid PRIMARY KEY);
    INSERT INTO app_security.principal VALUES('${id(1)}'),('${id(2)}');
    INSERT INTO app_security.customer VALUES('${id(3)}');`);
  await db.exec(seed);
});
after(()=>db.close());
beforeEach(()=>db.exec('TRUNCATE app_security.impersonation_audit,app_security.impersonation_session;'));

test('migration is repeatable and sessions default to bounded lifetime',async()=>{
  await db.exec(seed); await create();
  const { rows }=await db.query(`SELECT expires_at>created_at AS positive, expires_at-created_at<=interval '10 minutes 1 second' AS bounded FROM app_security.impersonation_session`);
  assert.deepEqual(rows,[{positive:true,bounded:true}]);
});
test('one outstanding session prevents nesting even after expiry or revocation',async()=>{
  await create();
  await db.exec(`UPDATE app_security.impersonation_session SET created_at=clock_timestamp()-interval '11 minutes',expires_at=clock_timestamp()-interval '1 minute',revoked_at=clock_timestamp()`);
  await assert.rejects(create(5),/unique constraint/);
});
test('ending explicitly permits a new session',async()=>{
  await create(); await db.exec('UPDATE app_security.impersonation_session SET ended_at=clock_timestamp()');
  await create(5);
  assert.equal((await db.query('SELECT count(*)::integer AS n FROM app_security.impersonation_session')).rows[0].n,2);
});
test('self targets and unknown identities cannot be persisted',async()=>{
  await assert.rejects(create(4,1),/check constraint/);
  await assert.rejects(create(4,99),/foreign key constraint/);
});
test('lifetime cannot be extended beyond bound',async()=>{
  await create();
  await assert.rejects(db.exec(`UPDATE app_security.impersonation_session SET expires_at=created_at+interval '1 hour'`),/check constraint/);
});
test('request replay is rejected while outcome records preserve both identities',async()=>{
  await create();
  const audit=(row,outcome)=>db.query(`INSERT INTO app_security.impersonation_audit
   (id,session_id,administrator_id,effective_principal_id,operation,request_id,outcome)
   VALUES($1,$2,$3,$4,'EveryArrow.event_manager.project_insert',$5,$6)`,[id(row),id(4),id(1),id(2),id(10),outcome]);
  await audit(11,'DISPATCHED'); await assert.rejects(audit(12,'DISPATCHED'),/unique constraint/);
  await audit(13,'SUCCEEDED');
  const rows=(await db.query('SELECT administrator_id,effective_principal_id,outcome FROM app_security.impersonation_audit ORDER BY recorded_at')).rows;
  assert.deepEqual(rows.map(r=>r.outcome),['DISPATCHED','SUCCEEDED']);
  assert.ok(rows.every(r=>r.administrator_id===id(1)&&r.effective_principal_id===id(2)));
});
test('session start and audit rollback together',async()=>{
  await db.exec('BEGIN'); await create();
  await assert.rejects(db.exec(`INSERT INTO app_security.impersonation_audit(id,operation,outcome) VALUES('${id(7)}','start','NOT_AN_OUTCOME')`),/check constraint/);
  await db.exec('ROLLBACK');
  assert.equal((await db.query('SELECT count(*)::integer AS n FROM app_security.impersonation_session')).rows[0].n,0);
});
