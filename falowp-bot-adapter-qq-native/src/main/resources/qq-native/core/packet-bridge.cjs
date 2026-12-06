'use strict';
const fs = require('node:fs');
const path = require('node:path');
const {createHash} = require('node:crypto');
const clients = {
    arm64: 'c4753e5d8617511d404c2913291ab51db38668eeceaed397f798080987ef6a44',
    x64: '81e4fc55328996902706dedecddb145114a74bf805702632ac6685027bd23c77'
};

function install(directory) {
    if (process.platform !== 'linux' || !clients[process.arch]) throw Error('Unsupported QQ packet platform');
    const fd = fs.openSync(path.join(directory, 'wrapper.node'), 'r');
    const hash = createHash('sha256'), block = Buffer.alloc(1024 * 1024);
    try {
        let count;
        while ((count = fs.readSync(fd, block, 0, block.length, null))) hash.update(block.subarray(0, count));
    } finally {
        fs.closeSync(fd);
    }
    if (hash.digest('hex') !== clients[process.arch]) throw Error('NTQQ version does not match the bundled packet bridge');
    require('./native/packet-linux-' + process.arch + '.node');
}

module.exports = {install};
