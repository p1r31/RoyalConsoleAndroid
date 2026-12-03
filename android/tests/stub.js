(function(){
  var q = [];
  var ws = new WebSocket('ws://127.0.0.1:__WS__');
  window.__rcWS = ws;
  ws.onopen = function(){ q.forEach(function(m){ ws.send(m) }); q = []; window.__rcReady = true; };
  ws.onmessage = function(ev){
    var m = JSON.parse(ev.data);
    if (m.t === 'res') window.__rcResolve(m.id, m.ok, m.ok ? JSON.stringify(m.val) : (m.err || 'error'));
    else if (m.t === 'evt') window.__rcEvt(m.ch, JSON.stringify(m.args || []));
  };
  function send(obj){ var s = JSON.stringify(obj); if (ws.readyState === 1) ws.send(s); else q.push(s); }
  window.RoyalAndroid = {
    invoke: function(ch, argsJson, cbId){ send({t:'invoke', id: +cbId, ch: ch, args: JSON.parse(argsJson)}); },
    send: function(ch, argsJson){ send({t:'send', ch: ch, args: JSON.parse(argsJson)}); },
    pickFiles: function(){}, notify: function(){}, zoom: function(){}, toggleKeyboard: function(){}
  };
})();
