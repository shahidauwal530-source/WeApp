const { app, server, io, start } = require('./src/index');

if (require.main === module) {
  start();
}

module.exports = { app, server, io, start };
