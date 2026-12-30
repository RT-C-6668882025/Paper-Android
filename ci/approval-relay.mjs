import https from 'node:https';
import fs from 'node:fs';
import { createRelay } from '../book-relay/relay.mjs';
const relay=createRelay({pairKey:'paper-test-only-pair-key-0123456789012345'});
const server=https.createServer({key:fs.readFileSync(process.argv[2]),cert:fs.readFileSync(process.argv[3])},(req,res)=>{console.log(req.method,req.url.startsWith('/mcp/')?'/mcp/…':req.url);relay.listeners('request')[0](req,res)}).listen(18789,'127.0.0.1',()=>console.log('fixture ready'));
server.on('tlsClientError',e=>console.error('fixture TLS',e.message));
