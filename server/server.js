const { app, start } = require('./src/index');

if (require.main === module) {
  start();
}

module.exports = { app, start };
