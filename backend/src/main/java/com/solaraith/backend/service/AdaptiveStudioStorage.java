package com.solaraith.backend.service;

import java.util.Map;

/** Fixed storage transport. The generated application alone defines records and domain behavior. */
final class AdaptiveStudioStorage {
    static final String API_PATH = "frontend/src/api.ts";

    private AdaptiveStudioStorage() {}

    static final String PREVIEW = """
            export async function readRecords<T>(): Promise<T[]> {
              return JSON.parse(localStorage.getItem('ais-preview-records') ?? '[]');
            }
            export async function writeRecords<T>(records: T[]): Promise<void> {
              localStorage.setItem('ais-preview-records', JSON.stringify(records));
            }
            """;
    static final String CLIENT = """
            export async function readRecords<T>(): Promise<T[]> {
              const response = await fetch('/api/records');
              if (!response.ok) throw new Error('Could not load records.');
              return response.json();
            }
            export async function writeRecords<T>(records: T[]): Promise<void> {
              const response = await fetch('/api/records', {method: 'PUT',
                headers: {'Content-Type':'application/json'}, body: JSON.stringify(records)});
              if (!response.ok) throw new Error('Could not save records.');
            }
            """;
    static final String SERVER = """
            import {createServer} from 'node:http';
            import {readFile} from 'node:fs/promises';
            import {DatabaseSync} from 'node:sqlite';
            const port = Number(process.env.PORT || 4174);
            const host = '127.0.0.1';
            if (!Number.isInteger(port) || port < 1024 || port > 65535) throw Error('Invalid port.');
            const origin = 'http://' + host + ':' + port;
            process.umask(0o077);
            const db = new DatabaseSync('records.sqlite');
            db.exec("CREATE TABLE IF NOT EXISTS state (id INTEGER PRIMARY KEY CHECK(id=1), records TEXT NOT NULL)");
            const read = db.prepare('SELECT records FROM state WHERE id=1');
            const write = db.prepare('INSERT INTO state VALUES(1,?) ON CONFLICT(id) DO UPDATE SET records=excluded.records');
            createServer(async (req,res) => {
              res.setHeader('X-Content-Type-Options','nosniff');
              res.setHeader('Content-Security-Policy',"default-src 'self'; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
              try {
                if (req.headers.host !== host + ':' + port) {res.writeHead(421).end(); return;}
                if (req.url === '/api/records') {
                  res.setHeader('Content-Type','application/json');
                  res.setHeader('Cache-Control','no-store');
                  if (req.method === 'GET') {res.end(read.get()?.records ?? '[]'); return;}
                  if (req.method !== 'PUT') {res.writeHead(405).end(); return;}
                  if (req.headers.origin !== origin || req.headers['content-type'] !== 'application/json') {
                    res.writeHead(403).end(); return;
                  }
                  let size=0;
                  const chunks=[];
                  for await (const chunk of req) {
                    size+=chunk.length;
                    if (size > 262144) {res.writeHead(413).end(); return;}
                    chunks.push(chunk);
                  }
                  let records;
                  try { records=JSON.parse(Buffer.concat(chunks).toString('utf8')); }
                  catch {res.writeHead(400).end(); return;}
                  if (!Array.isArray(records) || records.length>5000) {res.writeHead(400).end(); return;}
                  write.run(JSON.stringify(records));
                  res.writeHead(204).end();
                  return;
                }
                if (req.method !== 'GET') {res.writeHead(405).end(); return;}
                const url = req.url;
                const asset = /^[/]assets[/][\\w-]+[.](js|css)$/.exec(url);
                if (url !== '/' && !asset) {res.writeHead(404).end(); return;}
                const data = await readFile(url==='/'?'dist/index.html':'dist'+url);
                res.setHeader('Content-Type',url==='/'?'text/html; charset=utf-8':asset[1]==='js'?'text/javascript':'text/css');
                res.end(data);
              } catch {if(!res.headersSent) res.writeHead(500); res.end();}
            }).listen(port,host,()=>console.log('AIS local app '+origin));
            """;

    static Map<String,String> delivery() {
        return Map.of("server.mjs",SERVER,"README.md",
                "# Adaptive AI Studio with SQLite\n\nUse Node 22.13 or newer. Run npm install, npm run build, then node server.mjs. "
                +"Open http://127.0.0.1:4174. The app uses a local SQLite database and a same-origin records API. "
                +"This server is intended for one local user. The review preview uses browser storage as an isolated stand-in.\n");
    }
}
