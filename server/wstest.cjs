const WebSocket=require("ws");
const token=process.env.YAP_TOKEN;
if(!token) throw new Error("Set YAP_TOKEN to a valid session token");
const ws=new WebSocket("ws://127.0.0.1:8788/api/ws?token="+encodeURIComponent(token));
ws.on("open",()=>console.log("OPEN"));
ws.on("message",m=>console.log("MSG",m.toString().slice(0,100)));
ws.on("close",(c,r)=>{console.log("CLOSE",c,r.toString());process.exit(0)});
ws.on("error",e=>{console.log("ERR",e.message);process.exit(1)});
setTimeout(()=>process.exit(0),5000);
