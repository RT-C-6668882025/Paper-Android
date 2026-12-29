import express from 'express'
import {randomBytes,timingSafeEqual} from 'node:crypto'
import {rateLimit} from 'express-rate-limit'
import {mcpAuthRouter} from '@modelcontextprotocol/sdk/server/auth/router.js'
import {InvalidGrantError} from '@modelcontextprotocol/sdk/server/auth/errors.js'
const {DEVICE_KEY,OWNER_KEY,PUBLIC_URL,PORT=8307}=process.env
if(![DEVICE_KEY,OWNER_KEY].every(k=>/^[A-Za-z0-9_-]{32,128}$/.test(k||''))||DEVICE_KEY===OWNER_KEY)throw Error('Use two distinct random credentials')
const issuer=new URL(PUBLIC_URL), resource=new URL('/mcp',issuer)
if(issuer.protocol!=='https:'&&issuer.hostname!=='127.0.0.1')throw Error('Public URL requires TLS')
const app=express(), random=()=>randomBytes(32).toString('base64url')
const equal=(a,b)=>typeof a==='string'&&Buffer.byteLength(a)===Buffer.byteLength(b)&&timingSafeEqual(Buffer.from(a),Buffer.from(b))
const clients=new Map(),tickets=new Map(),codes=new Map(),tokens=new Map()
function put(map,value,ms){
 if(map.size>=256)throw Error('capacity')
 const id=random();map.set(id,value);setTimeout(()=>map.delete(id),ms).unref();return id
}
function grant(c,id){
 const rec=codes.get(id)
 if(!rec||rec.client!==c.client_id)throw new InvalidGrantError()
 return rec
}
const provider={
 clientsStore:{
  async getClient(id){return clients.get(id)},
  async registerClient(c){
   if(clients.size>=256||!c.redirect_uris.every(r=>{const u=new URL(r);return u.protocol==='https:'||(['localhost','127.0.0.1'].includes(u.hostname)&&u.protocol==='http:')}))throw Error('registration')
   let id=random(),client={...c,client_id:id,client_id_issued_at:Math.floor(Date.now()/1000)}
   clients.set(id,client);return client
  }
 },
 async authorize(c,p,res){
  if(p.resource&&p.resource.href!==resource.href)return res.sendStatus(400)
  const ticket=put(tickets,{client:c.client_id,...p},120000)
  const dest=new URL(p.redirectUri).origin.replace(/[^a-z0-9.:/-]/gi,'')
  res.set({'Content-Security-Policy':"default-src 'none'; frame-ancestors 'none'; form-action 'self'",'Referrer-Policy':'no-referrer'})
  res.type('html').send('<meta charset=utf-8><meta name=viewport content="width=device-width"><h2>Paper MCP</h2><p>仅当你发起连接且信任 '+dest+' 时继续。授权 15 分钟，可读取共享页并建议修改。</p><form method=post action=/consent><input type=hidden name=ticket value="'+ticket+'"><input type=password required placeholder="网关授权口令" name=password><button>允许访问</button></form>')
 },
 async challengeForAuthorizationCode(c,id){return grant(c,id).codeChallenge},
 async exchangeAuthorizationCode(c,id,verifier,uri,aud){
  const g=grant(c,id);codes.delete(id)
  if(uri!==g.redirectUri||aud&&aud.href!==resource.href)throw new InvalidGrantError()
  return {access_token:put(tokens,c.client_id,900000),token_type:'Bearer',expires_in:900,scope:'paper'}
 },
 async exchangeRefreshToken(){throw new InvalidGrantError()},
 async verifyAccessToken(token){
  if(!tokens.has(token))throw new InvalidGrantError()
  return {token,clientId:tokens.get(token),scopes:['paper'],resource}
 }
}
app.disable('x-powered-by')
app.use((req,res,next)=>{res.set('Cache-Control','no-store');next()})
app.use(mcpAuthRouter({provider,issuerUrl:issuer,resourceServerUrl:resource,scopesSupported:['paper']}))
app.post('/consent',rateLimit({windowMs:60000,limit:12}),express.urlencoded({extended:false,limit:'2kb'}),(req,res)=>{
 const g=tickets.get(req.body.ticket)
 if(!g||!equal(req.body.password,OWNER_KEY)||req.headers.origin&&req.headers.origin!==issuer.origin)return res.sendStatus(403)
 tickets.delete(req.body.ticket)
 const url=new URL(g.redirectUri);url.searchParams.set('code',put(codes,g,60000))
 if(g.state)url.searchParams.set('state',g.state)
 res.redirect(303,url.href)
})
let waiter=null,job=null,session=null,lastSeen=0
function invalidate(){tokens.clear();tickets.clear();codes.clear()}
function heartbeat(){return Date.now()-lastSeen<35000}
function sessionOf(body){const id=body?.session||'legacy';return typeof id==='string'&&/^[A-Za-z0-9_-]{1,128}$/.test(id)?id:null}
function validDevice(req,res){const id=sessionOf(req.body);if(!id||id!==session){res.sendStatus(409);return false}lastSeen=Date.now();return true}
setInterval(()=>{if(session&&!heartbeat()){clear('device disconnected');invalidate();session=null}},5000).unref()
function deliver(){
 if(!waiter||!job||job.sent)return
 job.sent=true;waiter.json({job:job.id,request:job.request});waiter=null
}
function clear(reason){
 if(job){clearTimeout(job.timer);job.res.status(503).json({error:reason});job=null}
 if(waiter){waiter.json({});waiter=null}
}
app.use('/device',(req,res,next)=>equal(req.headers.authorization,'Bearer '+DEVICE_KEY)?next():res.sendStatus(401),express.json({limit:'6mb'}))
app.post('/device/hello',(req,res)=>{
 const id=sessionOf(req.body);if(!id)return res.sendStatus(400)
 if(session&&session!==id){clear('new session');invalidate()}
 session=id;lastSeen=Date.now();res.json({})
})
app.post('/device/revoke',(req,res)=>{
 if(!validDevice(req,res))return
 clear('device revoked');invalidate();session=null;lastSeen=0;res.json({})
})
app.post('/device/poll',(req,res)=>{
 if(!validDevice(req,res))return
 if(waiter)waiter.json({})
 waiter=res;const t=setTimeout(()=>{if(waiter===res){waiter=null;res.json({})}},18000)
 res.on('close',()=>{clearTimeout(t);if(waiter===res)waiter=null});deliver()
})
app.post('/device/reply',(req,res)=>{
 if(!validDevice(req,res))return
 if(job&&job.id===req.body.job){
  clearTimeout(job.timer)
  if(req.body.response==null)job.res.status(202).end();else job.res.json(req.body.response)
  job=null
 }
 res.json({})
})
app.use('/mcp',(req,res,next)=>{
 if(req.headers.origin&&req.headers.origin!==issuer.origin)return res.sendStatus(403)
 const auth=req.headers.authorization||''
 if(!auth.startsWith('Bearer ')||!tokens.has(auth.slice(7)))return res.set('WWW-Authenticate','Bearer resource_metadata="'+issuer.origin+'/.well-known/oauth-protected-resource/mcp"').sendStatus(401)
 if(req.method!=='POST')return res.sendStatus(405)
 next()
})
app.post('/mcp',express.json({limit:'1450kb'}),(req,res)=>{
 if(req.body?.jsonrpc!=='2.0'||typeof req.body.method!=='string')return res.sendStatus(400)
 if(!session||!heartbeat())return res.status(503).json({error:'device offline'})
 if(job)return res.status(429).set('Retry-After','1').end()
 const id=random();job={id,res,request:req.body,timer:setTimeout(()=>clear('phone offline'),12000)}
 res.on('close',()=>{if(job?.id===id){clearTimeout(job.timer);job=null}})
 deliver()
})
app.listen(Number(PORT),'127.0.0.1',()=>console.log('Paper gateway listening on loopback'))
