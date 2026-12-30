import test from 'node:test';
import assert from 'node:assert/strict';
import {createRelay} from './relay.mjs';
import {randomUUID} from 'node:crypto';

test('pair, poll, commit once, receipt, revoke',async t=>{
 const pairKey=randomUUID();
 const server=createRelay({pairKey,pollWait:10,timeout:1500});
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 t.after(()=>server.close());
 const req=(path,key,data)=>fetch('http://127.0.0.1:'+server.address().port+path,{method:data?'POST':'GET',headers:{authorization:'Bearer '+key,'content-type':'application/json'},body:JSON.stringify(data)});
 const tools=[{name:'create_document'}];
 assert.equal((await req('/pair','wrong',{tools})).status,403);
 const {agentToken,deviceToken:d}=await (await req('/pair',pairKey,{tools})).json();
 const call=async(name,args)=> (await (await req('/mcp/'+agentToken,'',{jsonrpc:'2.0',id:1,method:'tools/call',params:{name,arguments:args}})).json()).result;
 assert.equal((await call('update_block',{})).isError,true);
 const id=randomUUID(),args={operation_id:id,content:'abc'};
 assert.equal((await call('create_document',args)).structuredContent.status,'offline');
 await req('/device/poll',d);
 const pending=call('create_document',args);
 let jobs=[];
 for(let i=0;i<10&&!jobs.length;i++)jobs=await (await req('/device/poll',d)).json();
 assert.deepEqual(jobs,[{id,name:'create_document',arguments:args}]);
 await req('/device/result',d,{id,result:{changed_count:1}});
 const first=await pending;
 assert.equal(first.structuredContent.status,'succeeded');
 assert.deepEqual(await call('create_document',args),first);
 assert.deepEqual(await call('get_operation_result',{request_id:id}),first);
 assert.equal((await call('create_document',{...args,content:'x'})).isError,true);
 await req('/device/close',d,{});
 assert.equal((await req('/mcp/'+agentToken,'',{})).status,404);
});

test('expired requests are not delivered on reconnect',async t=>{
 const pairKey=randomUUID();
 const server=createRelay({pairKey,pollWait:1,timeout:30,offlineAfter:150});
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 t.after(()=>server.close());
 const req=async(path,key,data)=>(await fetch('http://127.0.0.1:'+server.address().port+path,{method:data?'POST':'GET',headers:{authorization:'Bearer '+key},body:JSON.stringify(data)})).json();
 const {deviceToken:d,agentToken:a}=await req('/pair',pairKey,{tools:[{name:'create_document'}]});
 const call=async(name,args)=>(await req('/mcp/'+a,'',{jsonrpc:'2.0',id:1,method:'tools/call',params:{name,arguments:args}})).result.structuredContent;
 await req('/device/poll',d);
 const id=randomUUID();
 assert.equal((await call('create_document',{operation_id:id,content:'old'})).status,'pending');
 await new Promise(r=>setTimeout(r,200));
 assert.deepEqual(await req('/device/poll',d),[]);
 assert.equal((await call('get_operation_result',{request_id:id})).data_changed,false);
});
