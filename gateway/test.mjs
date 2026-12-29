import {spawn} from 'node:child_process'
import {once} from 'node:events'
import assert from 'node:assert/strict'
import {randomBytes,createHash} from 'node:crypto'
import {deflateSync} from 'node:zlib'
import {setTimeout as sleep} from 'node:timers/promises'
const rand=()=>randomBytes(32).toString('base64url')
const base='http://127.0.0.1:18307',device=rand(),owner=rand()
const server=spawn(process.execPath,['server.mjs'],{env:{...process.env,DEVICE_KEY:device,OWNER_KEY:owner,PORT:18307,PUBLIC_URL:base},stdio:['ignore','pipe','inherit']})
const post=(path,data,key='',form=false)=>fetch(base+path,{redirect:'manual',method:'POST',headers:{'content-type':form?'application/x-www-form-urlencoded':'application/json',...(key?{Authorization:'Bearer '+key}:{})},body:form?new URLSearchParams(data):JSON.stringify(data)})
try{
 await once(server.stdout,'data')
 assert.equal((await post('/mcp',{})).status,401)
 assert.equal((await post('/device/hello',{},owner)).status,401)
 const meta=await (await fetch(base+'/.well-known/oauth-protected-resource/mcp')).json()
 assert.equal(meta.resource,base+'/mcp')
 async function authorizeClient(){
 const redirect_uri='https://example.org/callback'
 const client=await (await post('/register',{redirect_uris:[redirect_uri],token_endpoint_auth_method:'none',grant_types:['authorization_code'],response_types:['code']})).json()
 assert(client.client_id,JSON.stringify(client))
 const verifier=rand()
 const query=new URLSearchParams({response_type:'code',client_id:client.client_id,redirect_uri,code_challenge:createHash('sha256').update(verifier).digest('base64url'),code_challenge_method:'S256',state:'test',resource:base+'/mcp'})
 const page=await (await fetch(base+'/authorize?'+query)).text()
 const ticket=page.match(/name=ticket value="([^"]+)"/)?.[1];assert(ticket,page.slice(0,200))
 assert.equal((await post('/consent',{ticket,password:'bad'},'',true)).status,403)
 const loc=(await post('/consent',{ticket,password:owner},'',true)).headers.get('location')
 const args={client_id:client.client_id,code_verifier:verifier,grant_type:'authorization_code',redirect_uri,code:new URL(loc).searchParams.get('code'),resource:base+'/mcp'}
 const token=await(await post('/token',args,'',true)).json()
 assert(token.access_token,JSON.stringify(token))
 assert.notEqual((await post('/token',args,'',true)).status,200)
 return token
 }
 let token=await authorizeClient()
 let session=rand()
 await post('/device/hello',{session},device)
 // Actual HTTP round-trip. This simulated phone only checks the transport payload;
 // Android CI separately exercises the real WorkspaceMcp/PaperStore ACL and receipt implementation.
 let rpcId=1
 const call=(name,arguments_={})=>({jsonrpc:'2.0',id:++rpcId,method:'tools/call',params:{name,arguments:arguments_}})
 async function roundtrip(request,handler){
  const pending=post('/mcp',request,token.access_token)
  const p=await(await post('/device/poll',{session},device)).json()
  assert.deepEqual(p.request,request)
  const result=await handler(p.request)
  const response={jsonrpc:'2.0',id:request.id,result}
  assert.equal((await post('/device/reply',{session,job:p.job,response},device)).status,200)
  const observed=await pending;assert.equal(observed.status,200)
  assert.deepEqual(await observed.json(),response)
  return result
 }
 function crc32(buffer){
  let crc=-1
  for(const x of buffer){crc^=x;for(let i=0;i<8;i++)crc=(crc>>>1)^((crc&1)?0xedb88320:0)}
  return (crc^-1)>>>0
 }
 function pngChunk(type,data){
  const head=Buffer.alloc(8),tail=Buffer.alloc(4);head.writeUInt32BE(data.length);head.write(type,4)
  tail.writeUInt32BE(crc32(Buffer.concat([Buffer.from(type),data])))
  return Buffer.concat([head,data,tail])
 }
 function makePng(){
  const w=768,h=768,header=Buffer.alloc(13);header.writeUInt32BE(w);header.writeUInt32BE(h,4);header[8]=8;header[9]=2
  const pixels=Buffer.alloc(h*(1+3*w));for(let y=0;y<h;y++)randomBytes(3*w).copy(pixels,y*(1+3*w)+1)
  return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),pngChunk('IHDR',header),pngChunk('IDAT',deflateSync(pixels)),pngChunk('IEND',Buffer.alloc(0))])
 }
 const image=makePng();assert(image.length>1024*1024)
 const digest=createHash('sha256').update(image).digest('hex')
 let received=Buffer.alloc(0),effectCount=0
 const receipts=new Map(),uploadId='relay-fixture'
 for(let offset=0;offset<image.length;offset+=256*1024){
  const part=image.subarray(offset,Math.min(offset+256*1024,image.length))
  const arguments_={upload_id:uploadId,offset,total_bytes:image.length,sha256:digest,mime_type:'image/png',data:part.toString('base64')}
  const receive=async req=>{
   const a=req.params.arguments,data=Buffer.from(a.data,'base64')
   assert.equal(a.total_bytes,image.length);assert.equal(a.sha256,digest);assert.equal(a.mime_type,'image/png')
   if(a.offset===received.length)received=Buffer.concat([received,data])
   else assert.deepEqual(received.subarray(a.offset,a.offset+data.length),data)
   return {content:[{type:'text',text:JSON.stringify({next_offset:received.length})}]}
  }
  await roundtrip(call('put_chunk',arguments_),receive)
  if(offset===0)await roundtrip(call('put_chunk',arguments_),receive)
 }
 assert.deepEqual(received,image)
 const finish=async req=>{
  const a=req.params.arguments
  if(!receipts.has(a.operation_id)){
   assert.equal(a.upload_id,uploadId);assert.equal(createHash('sha256').update(received).digest('hex'),digest)
   effectCount++;receipts.set(a.operation_id,{state:'applied',sha256:digest})
  }
  return {content:[{type:'text',text:JSON.stringify(receipts.get(a.operation_id))}]}
 }
 const fin={upload_id:uploadId,operation_id:'relay-op',expected_revision:7}
 await roundtrip(call('finish_upload',fin),finish);await roundtrip(call('finish_upload',fin),finish);assert.equal(effectCount,1)
 await roundtrip(call('change_status',{operation_id:'relay-op'}),async req=>({content:[{type:'text',text:JSON.stringify(receipts.get(req.params.arguments.operation_id))}]}))
 // The gateway does not know Paper's document ACL; verify scoped-denial result transits unchanged.
 await roundtrip(call('read_blocks',{block_ids:['outside-grant']}),async()=>({isError:true,content:[{type:'text',text:'denied by simulated scoped phone'}]}))
 const started=Date.now(),jobId='long-fixture'
 await roundtrip(call('recognize'),async()=>({content:[{type:'text',text:JSON.stringify({job_id:jobId,state:'running'})}]}))
 assert(Date.now()-started<5000,'async job must return before gateway request timeout')
 // Maintain the actual long-poll heartbeat while a simulated recognizer performs >25s of work.
 const idlePoll=post('/device/poll',{session},device)
 await sleep(26000)
 assert(Date.now()-started>=25000)
 assert.deepEqual(await(await idlePoll).json(),{})
 await roundtrip(call('get_job',{job_id:jobId}),async()=>({content:[{type:'text',text:JSON.stringify({job_id:jobId,state:'complete'})}]}))
 console.log('PAPER_GATEWAY_TRANSPORT_OK: actual HTTP >1MiB PNG chunks, retries, >25s async job, scoped error transit (simulated phone)')
 const request={jsonrpc:'2.0',method:'tools/list',id:1}
 const promise=post('/mcp',request,token.access_token)
 const packet=await(await post('/device/poll',{session},device)).json();assert.deepEqual(packet.request,request)
 const response={jsonrpc:'2.0',id:1,result:{tools:[]}}
 await post('/device/reply',{session,job:packet.job,response},device)
 assert.deepEqual(await(await promise).json(),response)
 assert.equal((await post('/device/revoke',{session:'wrong'},device)).status,409)
 const repeat=post('/mcp',request,token.access_token)
 const repeatPacket=await(await post('/device/poll',{session},device)).json();assert.deepEqual(repeatPacket.request,request)
 assert.equal((await post('/device/revoke',{session},device)).status,200)
 assert.equal((await repeat).status,503)
 assert.equal((await post('/mcp',request,token.access_token)).status,401)
 assert.equal((await post('/device/poll',{session},device)).status,409)
 const oldSession=session;session=rand()
 assert.equal((await post('/device/hello',{session},device)).status,200)
 assert.equal((await post('/device/reply',{session:oldSession,job:repeatPacket.job,response},device)).status,409)
 token=await authorizeClient()
 const rotatePending=post('/mcp',request,token.access_token)
 const rotatePacket=await(await post('/device/poll',{session},device)).json();assert.deepEqual(rotatePacket.request,request)
 assert.equal((await post('/device/hello',{session:rand()},device)).status,200)
 assert.equal((await rotatePending).status,503)
 assert.equal((await post('/mcp',request,token.access_token)).status,401)
 console.log('PAPER_GATEWAY_OK: in-flight revocation, old reply/token refusal, OAuth PKCE, replay refusal, device relay, HTTP JSON RPC')
}finally{server.kill()}
