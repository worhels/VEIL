const path = require('node:path');
const {spawn,execFileSync} = require('node:child_process');
const sdk = process.env.ANDROID_HOME || path.join(process.env.LOCALAPPDATA,'Android','Sdk');
const adb = path.join(sdk,'platform-tools','adb.exe');
const run = (...args) => execFileSync(adb,args,{encoding:'utf8',windowsHide:true,timeout:15000}).trim();
const phone = (port,...args) => run('-s','emulator-'+port,...args);
async function ready(port,name) {
    if (!run('devices').includes('emulator-'+port+'\t')) {
        spawn(path.join(sdk,'emulator','emulator.exe'),['-avd',name,'-port',String(port)],{stdio:'ignore',detached:true}).unref();
    }
    for(let i=0;i<150;i++){
        if(run('devices').includes('emulator-'+port+'\tdevice') && phone(port,'shell','getprop','sys.boot_completed')==='1'){
            if(phone(port,'emu','avd','name').split(/\s/)[0]!==name) throw Error('Unexpected emulator on '+port);
            return;
        }
        await new Promise(resolve=>setTimeout(resolve,1000));
    }
    throw Error('Boot timeout: '+name);
}
(async()=>{
    await ready(5554,'Medium_Phone_API_37.0');
    await ready(5556,'VEIL_Receiver');
    const forward=run('forward','--list').split('\n').find(line=>line.startsWith('emulator-5554 ') && line.trim().endsWith(' tcp:8787'));
    const endpoint=forward?forward.split(' ')[1]:'tcp:'+phone(5554,'forward','tcp:0','tcp:8787');
    phone(5556,'reverse','tcp:8787',endpoint);
    phone(5554,'shell','run-as ua.veil sh -c "mkdir -p files && echo 127.0.0.1 > files/bridge.host"');
    for(const port of [5554,5556]) phone(port,'shell','am','start','-n','ua.veil/.MainActivity');
    process.stdout.write('VEIL: 5554 -> 5556 (browser: http://127.0.0.1:8787)\n');
})();
