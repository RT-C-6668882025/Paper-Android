import https from 'node:https';
import fs from 'node:fs';
import { createRelay } from '../book-relay/relay.mjs';
const relay=createRelay({pairKey:'paper-test-only-pair-key-0123456789012345'});
https.createServer({key:fs.readFileSync(process.argv[2]),cert:fs.readFileSync(process.argv[3])},relay.listeners('request')[0]).listen(18789,'127.0.0.1');
