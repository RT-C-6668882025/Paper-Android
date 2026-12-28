import {spawn} from 'node:child_process'
import {once} from 'node:events'
import assert from 'node:assert/strict'
import {randomBytes,createHash} from 'node:crypto'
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
 await post('/device/hello',{},device)
 const request={jsonrpc:'2.0',method:'tools/list',id:1}
 const promise=post('/mcp',request,token.access_token)
 const packet=await(await post('/device/poll',{},device)).json();assert.deepEqual(packet.request,request)
 const response={jsonrpc:'2.0',id:1,result:{tools:[]}}
 await post('/device/reply',{job:packet.job,response},device)
 assert.deepEqual(await(await promise).json(),response)
 console.log('PAPER_GATEWAY_OK: OAuth PKCE, replay refusal, device relay, HTTP JSON RPC')
}finally{server.kill()}
