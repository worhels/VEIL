const net = require('node:net');
const os = require('node:os');
const path = require('node:path');
const {execFileSync} = require('node:child_process');

const adb = path.join(process.env.ANDROID_HOME || path.join(process.env.LOCALAPPDATA, 'Android','Sdk'),'platform-tools','adb.exe');
const target = process.env.VEIL_SERIAL || 'emulator-5554';
const run = (...args) => execFileSync(adb,['-s',target,...args],{encoding:'utf8',windowsHide:true});
const nic = Object.values(os.networkInterfaces()).flat().find(i =>
    i.family==='IPv4' && !i.internal && (process.argv[2] ? i.address===process.argv[2] :
        /^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(i.address)));
if (!nic) throw Error('Specify the LAN IPv4 address as the first argument');
const subnet = new net.BlockList();
subnet.addSubnet(nic.address,Number(nic.cidr.split('/')[1]));
run('shell','run-as','ua.veil','mkdir','-p','files');
run('shell','run-as','ua.veil','sh','-c',"'echo "+nic.address+" > files/bridge.host'");
const port=Number(run('forward','tcp:0','tcp:8787').trim());
process.on('exit',()=>{try{run('forward','--remove','tcp:'+port)}catch{}});
const server=net.createServer(client=>{
    if(!subnet.check(client.remoteAddress))return client.destroy();
    const upstream=net.connect(port,'127.0.0.1');
    const close=()=>{client.destroy(); upstream.destroy()};
    for (const socket of [client,upstream]){
        socket.setTimeout(30000,close);
        socket.on('error',close);
        socket.on('close',close);
    }
    client.pipe(upstream).pipe(client);
});
server.maxConnections=5;
server.listen(8787,nic.address);
process.stdout.write('VEIL Bridge '+nic.address+':8787 · 30 min\n');
setTimeout(()=>process.exit(0),1800000);
process.on('SIGINT',()=>process.exit(0));
