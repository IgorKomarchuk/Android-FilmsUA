'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const { exportCatalog } = require('../catalog-sync/export.cjs');
const { sha } = require('../catalog-sync/public.cjs');

const script = path.resolve(__dirname, '../catalog-sync/sign.cjs');
const init = path.resolve(__dirname, '../catalog-sync/init-signing.ps1');
const fixture = {
    categories: [{cid:'drama',category_name:'Драма'}],
    movies: [{vid:'movie-001',cat_id:'drama',title:'Вибір',url:'https://media.invalid/preview.mp4'}]
};

function temporary(t) {
    const parent = path.resolve(os.tmpdir());
    const root = fs.mkdtempSync(path.join(parent, 'film-signing-test-'));
    t.after(() => {
        if (path.dirname(root) === parent && path.basename(root).startsWith('film-signing-test-')) {
            fs.rmSync(root, {recursive:true, force:true});
        }
    });
    return root;
}

function invoke(file, args, expected) {
    const result = spawnSync(file, args, {encoding:'utf8', windowsHide:true, timeout:240000});
    assert.ifError(result.error);
    assert.doesNotMatch(result.stdout + result.stderr, /PRIVATE KEY|protected-value-test|test-secret-token|[a-zA-Z0-9+/=]{128,}/);
    assert.equal(result.status === 0, expected, 'Unexpected CLI exit code ' + result.status);
}

function sign(state, dir, expected, verify=false) {
    invoke(process.execPath, [script,'--state',state,'--dir',dir,...(verify?['--verify-only']:[])], expected);
}

test('signing rejects extra files, project state, symlinks, and injected manifest or movie fields', async t => {
    const { validateRoot } = require('../catalog-sync/sign.cjs');
    const root = temporary(t);
    const output = path.join(root,'publish','candidate');
    await exportCatalog({input:fixture,out:output});
    const base = path.join(output,'catalog','v1');
    const manifestFile = path.join(base,'manifest.json');
    const manifestBytes = fs.readFileSync(manifestFile);
    assert.deepEqual(validateRoot(root,output).bytes,manifestBytes);
    assert.throws(()=>validateRoot(output,output));
    assert.throws(()=>validateRoot(base,output));
    for (const name of ['.env','credentials.json','catalog/secret.txt','catalog/v1/extra.json','_headers']) {
        const file = path.join(output,name);
        fs.writeFileSync(file,'protected-value-test');
        assert.throws(()=>validateRoot(root,output));
        fs.unlinkSync(file);
    }
    const linked = path.join(root,'export-link');
    fs.symlinkSync(output,linked,'junction');
    assert.throws(()=>validateRoot(root,linked));
    const manifest = JSON.parse(manifestBytes);
    fs.writeFileSync(manifestFile, JSON.stringify({...manifest, token:'test-secret-token'}));
    assert.throws(()=>validateRoot(root,output));
    const shard = manifest.shards[0];
    const old = path.join(base,shard.file);
    fs.writeFileSync(manifestFile, manifestBytes);
    fs.appendFileSync(old,' ');
    assert.throws(()=>validateRoot(root,output));
    // A malicious export could recalculate its own hashes after including a private field.
    const payload = Buffer.from(JSON.stringify([{...JSON.parse(fs.readFileSync(old))[0],password:'test-secret-token'}]));
    shard.sha256=sha(payload);
    shard.file=shard.sha256+'.json';
    shard.bytes=payload.length;
    manifest.version=require('../catalog-sync/public.cjs').versionOf(manifest);
    fs.unlinkSync(old);
    fs.writeFileSync(path.join(base,shard.file),payload);
    fs.writeFileSync(manifestFile,JSON.stringify(manifest));
    assert.throws(()=>validateRoot(root,output));
});

test('PowerShell DPAPI bootstrap is exclusive and signs only the exact validated public manifest', {
    skip:process.platform !== 'win32' ? 'Windows DPAPI required' : false
}, async t => {
    const root=temporary(t);
    const state=path.join(root,'new-test-state');
    const dir=path.join(state,'publish','runs','test');
    const runInit = ok => invoke('pwsh.exe',['-NoLogo','-NoProfile','-NonInteractive','-File',init,'-State',state],ok);
    runInit(true);
    const keyFile=path.join(state,'private','catalog-v1.dpapi');
    const protectedHash=sha(fs.readFileSync(keyFile));
    runInit(false);
    assert.equal(sha(fs.readFileSync(keyFile)),protectedHash);
    const spki=Buffer.from(fs.readFileSync(path.join(state,'public-key.txt'),'utf8').trim(),'base64');
    const key=crypto.createPublicKey({key:spki,format:'der',type:'spki'});
    const projectName='film-tube-'+sha(spki).slice(0,14);
    const nameFile=path.join(state,'project-name.txt');
    assert.equal(fs.readFileSync(nameFile,'utf8').trim(),projectName);
    await exportCatalog({out:dir,input:fixture});
    const v1=path.join(dir,'catalog','v1');
    const bytes=fs.readFileSync(path.join(v1,'manifest.json'));
    const sigFile=path.join(v1,sha(bytes)+'.sig');
    fs.writeFileSync(nameFile,'film-tube-00000000000000');
    sign(state,dir,false);
    assert.ok(!fs.existsSync(sigFile));
    fs.writeFileSync(nameFile,projectName);
    sign(state,dir,true);
    const signature=fs.readFileSync(sigFile);
    assert.equal(signature.length,384);
    assert.ok(crypto.verify('sha256',bytes,{key,padding:crypto.constants.RSA_PKCS1_PADDING},signature));
    assert.ok(!crypto.verify('sha256',Buffer.concat([bytes,Buffer.from(' ')]),key,signature));
    const headers=fs.readFileSync(path.join(dir,'_headers'),'utf8');
    assert.match(headers,/manifest\.json\n\s+Cache-Control: .*revalidate/);
    assert.match(headers,/immutable/);
    assert.match(headers,/nosniff/);
    const other=path.join(state,'another');
    await exportCatalog({out:other,input:fixture});
    fs.writeFileSync(keyFile,'corrupt-encrypted-test-key');
    sign(state,other,false);
    assert.ok(!fs.existsSync(path.join(other,'_headers')));
    sign(state,dir,true,true);
    signature[0]^=1;
    fs.writeFileSync(sigFile,signature);
    sign(state,dir,false,true);
    sign(state,dir,false);
});
