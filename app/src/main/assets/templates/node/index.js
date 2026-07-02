console.log('🚀 to Operit Node.js item！');

const http = require('http');

const hostname = '127.0.0.1';
const port = 3000;

const server = http.createServer((req, res) => {
    res.statusCode = 200;
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.end(`
    <!DOCTYPE html>
    <html>
    <head>
      <meta charset="UTF-8">
      <title>Operit Node.js</title>
      <style>
        body {
          font-family: system-ui, sans-serif;
          max-width: 800px;
          margin: 50px auto;
          padding: 20px;
          text-align: center;
        }
        h1 { color: #68a063; }
      </style>
    </head>
    <body>
      <h1>🟢 Node.js servicemedium</h1>
      <p>！ Operit Node.js itemalreadysuccessstart。</p>
      <p>servicein http://${hostname}:${port}</p>
    </body>
    </html>
  `);
});

server.listen(port, hostname, () => {
    console.log(`✅ servicein http://${hostname}:${port}/`);
    console.log('💡 ： index.js filebackrestartservicewithmore');
});
