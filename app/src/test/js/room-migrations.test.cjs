// Offline supplementary migration test (Node 24). Uses only exported schemas and Database.kt.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {DatabaseSync} = require('node:sqlite');
const {readFileSync} = require('node:fs');
const {resolve} = require('node:path');
const read = file => readFileSync(resolve(__dirname, '../../..', file), 'utf8');
const source = read('src/main/java/com/zeder11/kejian/data/Database.kt');
const schema = v => JSON.parse(read('schemas/com.zeder11.kejian.data.KeJianDatabase/'+v+'.json')).database;
function fresh(v) {
    const db = new DatabaseSync(':memory:');
    db.exec('PRAGMA foreign_keys=ON');
    for (const e of schema(v).entities) {
        for (const statement of [e,...(e.indices || [])]) {
            db.exec(statement.createSql.replaceAll('$'+'{TABLE_NAME}',e.tableName));
        }
    }
    return db;
}
function snapshot(db) {
    const query = sql => db.prepare(sql).all();
    const result = {};
    for (const {name} of query("select name from sqlite_master where type='table' and name not like 'sqlite_%' order by name")) {
        // Older migrations add SQL defaults where Kotlin supplies defaults on fresh installs.
        const columns = query('pragma table_info('+name+')').map(({name,type,notnull,pk})=>[name,type,notnull,pk]);
        const refs = query('pragma foreign_key_list('+name+')');
        const indices = query('pragma index_list('+name+')').filter(i=>i.origin==='c')
            .map(i=>[i.name,i.unique,query('pragma index_info('+i.name+')').map(x=>x.name)]).sort();
        result[name] = {columns,refs,indices};
    }
    return result;
}
for (let start=1; start<10; start++) {
    test('Room '+start+' to 10 keeps a synthetic course and matches all intermediate schemas',()=>{
        const db=fresh(start);
        try {
            const info=db.prepare('pragma table_info(courses)').all();
            const values=info.map(c=>c.name==='id'?'id-1':c.name==='name'?'Sample':c.type==='TEXT'?'':1);
            db.prepare('insert into courses values ('+values.map(()=>'?').join(',')+')').run(...values);
            for(let v=start;v<10;v++) {
                const block=source.split('val MIGRATION_'+v+'_'+(v+1)+' =')[1].split(/val MIGRATION_|fun create\(/)[0];
                const sql=[...block.matchAll(/db\.execSQL\(\s*(?:"""([\s\S]*?)"""|"([^"]*)")/g)];
                assert.ok(sql.length>0);
                assert.equal(sql.length,block.match(/db\.execSQL\(/g).length);
                db.exec('BEGIN');
                for(const [,multi,line] of sql) db.exec(multi||line);
                db.exec('COMMIT');
                const expected=fresh(v+1);
                try {assert.deepEqual(snapshot(db),snapshot(expected));} finally {expected.close();}
                assert.deepEqual(db.prepare('pragma foreign_key_check').all(),[]);
            }
            const c=db.prepare("select * from courses where id='id-1'").get();
            assert.equal(c.name,'Sample');
            assert.equal(c.courseCode,'');
            assert.equal(c.teachingClass,'');
        } finally { db.close(); }
    });
}
