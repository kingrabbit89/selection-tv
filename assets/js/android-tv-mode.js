(async()=>{
 const formatterScript=document.currentScript?.src||location.href;
 if(!window.SelectionTVRatingFormat){
   await (window.SelectionTVRatingFormatReady||=new Promise(resolve=>{
     const script=document.createElement('script');
     script.src=new URL('rating-format.js'+new URL(formatterScript).search,formatterScript).href;
     script.onload=script.onerror=resolve;document.head.append(script);setTimeout(resolve,4000);
   }));
   if(!window.SelectionTVRatingFormat){
     // Preserve the recorded values when optional formatting cannot load.
     const entries=ratings=>Object.entries(ratings||{}).filter(([,v])=>['string','number'].includes(typeof v)&&String(v).trim()).map(([key,value])=>({label:({imdb:'IMDb',sc:'SensCritique',senscritique:'SensCritique'}[key]||key)+' '+value}));
     window.SelectionTVRatingFormat={entries,labels:ratings=>entries(ratings).map(x=>x.label),appendTo(box,ratings){for(const {label} of entries(ratings)){const pill=document.createElement('span');pill.className='rating-pill';pill.textContent=label;box.append(pill)}return box}};
   }
 }

  if(new URLSearchParams(location.search).get('tv')!=='1')return;

  const REQUIRED_ANDROID_PROTOCOL=4;
  const detectedAndroidProtocol=(()=>{try{return Number(window.SelectionTvAndroid?.protocolVersion?.()||0)}catch{return 0}})();
  const androidBridgeCompatible=detectedAndroidProtocol>=REQUIRED_ANDROID_PROTOCOL;
  const androidBridgeV5=(()=>{try{return typeof window.SelectionTvAndroid?.playItem==='function'}catch{return false}})();
  window.SelectionTvAndroidRequiredProtocol=REQUIRED_ANDROID_PROTOCOL;
  window.SelectionTvAndroidDetectedProtocol=detectedAndroidProtocol;

  const clean=s=>String(s||'').replace(/\s+/g,' ').trim();
  const norm=s=>String(s||'').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g,'').replace(/[^a-z0-9]+/g,' ').trim();
  const SELECTOR='article.week-card,article.feature,article.list-card,article.platform:not(.jellyfin-private-upload),article.release-card,article.expire-card,article.radar-card,article.torrent-card,table.schedule tbody tr';
  const POSITIVE_TTL=30*24*60*60*1000;
  const QUICK_CONCURRENCY=2;
  const DEEP_CONCURRENCY=2;
  const NAVIGATION_QUIET_MS=380;
  const QUICK_PUMP_GAP_MS=50;
  const WATCHLIST_STORE='selectionTV_saved_v1';

  document.documentElement.classList.add('android-tv-mode');
  document.body.classList.add('android-tv-mode');

  const style=document.createElement('style');
  style.textContent=`
    :root{
      --tv-bg:#0a0c10;
      --tv-surface:#131720;
      --tv-surface-2:#1b212d;
      --tv-ink:#f6f1e7;
      --tv-ink-soft:#d7d1c5;
      --tv-muted:#948f85;
      --tv-gold:#dfb871;
      --tv-gold-soft:rgba(223,184,113,.15);
      --tv-gold-line:rgba(223,184,113,.45);
      --tv-emerald:#46bc80;
      --tv-emerald-bg:rgba(19,56,37,.94);
      --tv-emerald-ink:#e3faec;
      --tv-amber:#e7934f;
      --tv-amber-bg:rgba(71,39,14,.94);
      --tv-amber-ink:#ffebd9;
      --tv-line:rgba(246,241,231,.11);
      --tv-serif:Georgia,'Times New Roman',serif;
      --tv-sans:Inter,Arial,Helvetica,sans-serif;
    }
    *{box-sizing:border-box}
    html.android-tv-mode,body.android-tv-mode{
      margin:0!important;padding:0!important;
      background:var(--tv-bg)!important;color:var(--tv-ink)!important;
      font-family:var(--tv-sans)!important;
      overflow-x:hidden!important;scroll-behavior:auto!important;
      -webkit-font-smoothing:antialiased;
    }
    body.android-tv-mode .book,body.android-tv-mode>.toolbar{display:none!important}

    .stv-tv-shell{
      min-height:100vh;background:var(--tv-bg);
      display:flex;flex-direction:column;
      padding-bottom:44px;
    }

    /* Top cinema navigation bar */
    .stv-tv-header{
      position:sticky;top:0;z-index:40;
      display:flex;align-items:center;gap:10px;
      padding:9px 36px;min-height:52px;
      background:rgba(10,12,16,.96);
      border-bottom:1px solid var(--tv-line);
    }
    .stv-tv-brand{
      display:flex;align-items:baseline;gap:8px;flex-shrink:0;margin-right:4px;
    }
    .stv-tv-brand-name{
      font:700 16px/1 var(--tv-serif);letter-spacing:.07em;color:var(--tv-ink);
      text-transform:uppercase;
    }
    .stv-tv-brand-week{
      font:700 11px/1 var(--tv-sans);color:var(--tv-gold);
      letter-spacing:.05em;font-variant-numeric:tabular-nums;
      padding:3px 6px;border-radius:4px;background:var(--tv-gold-soft);
    }
    .stv-tv-tabs{
      display:flex;align-items:center;gap:4px;flex:1;min-width:0;overflow-x:auto;scrollbar-width:none;
    }
    .stv-tv-tabs::-webkit-scrollbar{display:none}
    .stv-tv-tab,.stv-tv-tool{
      appearance:none;border:1px solid transparent;border-radius:999px;
      background:transparent;color:var(--tv-muted);
      padding:6px 11px;font:600 12.5px/1.1 var(--tv-sans);
      white-space:nowrap;cursor:pointer;outline:none;flex-shrink:0;
      font-variant-numeric:tabular-nums;
    }
    .stv-tv-tab.is-active{
      color:var(--tv-ink);background:rgba(246,241,231,.10);
      border-color:rgba(246,241,231,.18);
    }
    .stv-tv-tab .stv-tv-tab-count{
      margin-left:5px;font-size:11px;color:var(--tv-gold);font-weight:700;
    }
    .stv-tv-tools{display:flex;align-items:center;gap:6px;flex-shrink:0}
    .stv-tv-tool{
      border-color:var(--tv-line);background:rgba(255,255,255,.04);color:var(--tv-ink-soft);
      font-size:12px;padding:6px 11px;
    }
    .stv-tv-tool.is-active{
      border-color:var(--tv-gold-line);background:var(--tv-gold-soft);color:var(--tv-gold);
    }
    .stv-tv-tab.is-focused,.stv-tv-tool.is-focused{
      background:var(--tv-gold)!important;color:#12100c!important;border-color:var(--tv-gold)!important;
      outline:2px solid #fff;outline-offset:2px;
    }
    .stv-tv-tab.is-focused .stv-tv-tab-count{color:#12100c!important}

    .stv-tv-sync{
      position:fixed;right:20px;bottom:14px;z-index:60;
      display:inline-flex;align-items:center;gap:7px;
      padding:6px 12px;border-radius:999px;
      background:rgba(15,19,27,.92);border:1px solid var(--tv-line);
      font:600 11px/1.1 var(--tv-sans);color:var(--tv-muted);
      white-space:nowrap;font-variant-numeric:tabular-nums;
      box-shadow:0 8px 24px rgba(0,0,0,.45);pointer-events:none;
    }
    .stv-tv-sync.is-hidden{display:none}
    .stv-tv-sync.is-warn{border-color:var(--tv-amber);color:var(--tv-amber-ink);background:var(--tv-amber-bg)}
    .stv-tv-sync-dot{width:7px;height:7px;border-radius:50%;background:var(--tv-gold);flex-shrink:0}
    .stv-tv-sync.is-warn .stv-tv-sync-dot{background:var(--tv-amber)}

    /* Fixed Cinema Hero Stage */
    .stv-tv-hero{
      position:sticky;top:54px;z-index:30;
      height:clamp(242px,38vh,328px);
      background:linear-gradient(180deg,#0f131b 0%,#0a0c10 100%);
      border-bottom:1px solid var(--tv-line);
      overflow:hidden;
    }
    .stv-tv-hero-art{
      position:absolute;right:0;top:0;bottom:0;width:54%;
      background-size:cover;background-position:center 22%;
      opacity:.34;pointer-events:none;
    }
    .stv-tv-hero-art::after{
      content:"";position:absolute;inset:0;
      background:
        linear-gradient(90deg,#0b0e14 0%,rgba(11,14,20,.92) 22%,rgba(11,14,20,.38) 62%,rgba(11,14,20,.65) 100%),
        linear-gradient(180deg,rgba(11,14,20,.25) 0%,rgba(10,12,16,.95) 100%);
    }
    .stv-tv-hero-inner{
      position:relative;z-index:2;
      height:100%;padding:20px 44px 16px;
      display:flex;align-items:stretch;justify-content:space-between;gap:28px;
    }
    .stv-tv-hero-copy{
      flex:1;min-width:0;max-width:780px;
      display:flex;flex-direction:column;justify-content:space-between;
    }
    .stv-tv-hero-kicker{
      display:flex;align-items:center;flex-wrap:wrap;gap:8px;
      font:700 11px/1.2 var(--tv-sans);letter-spacing:.12em;text-transform:uppercase;
      color:var(--tv-gold);margin-bottom:6px;
    }
    .stv-tv-chip{
      display:inline-flex;align-items:center;gap:5px;
      padding:3px 8px;border-radius:4px;
      font:700 10.5px/1.15 var(--tv-sans);letter-spacing:.03em;text-transform:none;
      border:1px solid var(--tv-line);background:rgba(255,255,255,.06);color:var(--tv-ink-soft);
    }
    .stv-tv-chip.gold{border-color:var(--tv-gold-line);background:var(--tv-gold-soft);color:#f6dfad}
    .stv-tv-chip.emerald{border-color:rgba(70,188,128,.55);background:var(--tv-emerald-bg);color:var(--tv-emerald-ink)}
    .stv-tv-chip.amber{border-color:rgba(231,147,79,.6);background:var(--tv-amber-bg);color:var(--tv-amber-ink)}
    .stv-tv-chip.muted{border-color:rgba(255,255,255,.12);background:rgba(255,255,255,.04);color:var(--tv-muted)}

    .stv-tv-hero-title{
      margin:0 0 6px;
      font:700 clamp(24px,2.5vw,34px)/1.08 var(--tv-serif);
      color:var(--tv-ink);letter-spacing:-.015em;
      display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2;overflow:hidden;
    }
    .stv-tv-hero-meta{
      display:flex;flex-wrap:wrap;align-items:center;gap:6px 12px;
      margin:0 0 9px;font:500 13px/1.3 var(--tv-sans);color:var(--tv-ink-soft);
      font-variant-numeric:tabular-nums;
    }
    .stv-tv-hero-endtime{color:var(--tv-gold);font-weight:700}
    .stv-tv-hero-badges{
      display:flex;flex-wrap:wrap;align-items:center;gap:7px;margin-bottom:10px;
    }
    .stv-tv-hero-desc{
      margin:0;font:400 14.5px/1.46 var(--tv-serif);color:#e5dfd4;
      display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:3;overflow:hidden;
      max-width:68ch;
    }
    .stv-tv-hero-foot{
      display:flex;align-items:center;gap:14px;flex-wrap:wrap;
      margin-top:10px;font:600 11.5px/1.2 var(--tv-sans);color:var(--tv-muted);
    }
    .stv-tv-hero-foot strong{color:var(--tv-ink)}
    .stv-tv-hero-poster-card{
      width:146px;flex-shrink:0;align-self:center;
      aspect-ratio:2/3;border-radius:7px;overflow:hidden;
      background:var(--tv-surface-2);
      border:1px solid rgba(255,255,255,.14);
      box-shadow:0 18px 40px rgba(0,0,0,.55);
      display:none;
    }
    .stv-tv-hero-poster-card.has-img{display:block}
    .stv-tv-hero-poster-card img{width:100%;height:100%;object-fit:cover;display:block}

    /* Rails / Carousels */
    .stv-tv-rails{
      flex:1;padding:14px 0 36px;
      display:flex;flex-direction:column;gap:8px;
    }
    .stv-tv-rail{padding:8px 0 6px}
    .stv-tv-rail-head{
      display:flex;align-items:baseline;justify-content:space-between;gap:12px;
      padding:0 44px 8px;
    }
    .stv-tv-rail-title{
      margin:0;font:700 17px/1.2 var(--tv-serif);color:var(--tv-ink);letter-spacing:.005em;
    }
    .stv-tv-rail-sub{
      font:600 12px/1.2 var(--tv-sans);color:var(--tv-muted);font-variant-numeric:tabular-nums;
    }
    .stv-tv-rail-track{
      display:flex;gap:16px;
      overflow-x:auto;overflow-y:visible;
      padding:8px 44px 12px;
      scrollbar-width:none;
    }
    .stv-tv-rail-track::-webkit-scrollbar{display:none}

    .stv-tv-tile{
      position:relative;flex:0 0 148px;width:148px;min-width:148px;
      padding:0;border:0;border-radius:7px;background:transparent;color:var(--tv-ink);
      text-align:left;outline:none;cursor:pointer;contain:layout style;
    }
    .stv-tv-poster-wrap{
      position:relative;width:100%;aspect-ratio:2/3;
      border-radius:7px;overflow:hidden;
      background:var(--tv-surface-2);
      border:1px solid rgba(255,255,255,.10);
    }
    .stv-tv-poster{
      width:100%;height:100%;object-fit:cover;display:block;
      filter:brightness(.86);
    }
    .stv-tv-tile.is-found .stv-tv-poster{filter:brightness(.98)}
    .stv-tv-tile.is-played .stv-tv-poster{filter:brightness(.62) saturate(.7)}
    .stv-tv-tile.is-focused .stv-tv-poster{filter:brightness(1.04) saturate(1.04)}
    .stv-tv-placeholder{
      width:100%;height:100%;display:flex;align-items:flex-end;
      padding:12px;font:700 14px/1.2 var(--tv-serif);
      background:linear-gradient(160deg,#1f2836 0%,#121720 100%);color:var(--tv-ink-soft);
    }

    /* Minimal, respectful poster badges (no grey "Non retrouvé" clutter) */
    .stv-tv-badge-bl{
      position:absolute;left:7px;bottom:7px;z-index:3;
      display:inline-flex;align-items:center;gap:4px;
      padding:3px 7px;border-radius:4px;
      font:700 10px/1.1 var(--tv-sans);letter-spacing:.02em;
    }
    .stv-tv-badge-bl.found{
      background:var(--tv-emerald-bg);border:1px solid rgba(70,188,128,.65);color:var(--tv-emerald-ink);
    }
    .stv-tv-badge-bl.played{
      background:rgba(15,20,28,.88);border:1px solid rgba(246,241,231,.25);color:#cbd5e1;
    }
    .stv-tv-badge-bl.checking{
      background:rgba(48,39,22,.9);border:1px solid rgba(223,184,113,.45);color:#f3dca8;
    }
    .stv-tv-badge-bl.hidden{display:none}

    .stv-tv-badge-tr{
      position:absolute;right:7px;top:7px;z-index:3;
      display:flex;flex-direction:column;align-items:flex-end;gap:4px;
    }
    .stv-tv-mini-pill{
      padding:3px 6px;border-radius:4px;
      font:700 9.5px/1.05 var(--tv-sans);letter-spacing:.03em;text-transform:uppercase;
    }
    .stv-tv-mini-pill.reserve{background:rgba(18,30,48,.92);border:1px solid rgba(145,172,204,.55);color:#e4f0ff}
    .stv-tv-mini-pill.expire{background:var(--tv-amber-bg);border:1px solid rgba(231,147,79,.7);color:var(--tv-amber-ink)}
    .stv-tv-mini-pill.wish{background:rgba(38,30,15,.92);border:1px solid var(--tv-gold-line);color:var(--tv-gold)}
    .stv-tv-mini-pill.saved{background:rgba(30,22,42,.92);border:1px solid rgba(196,160,232,.6);color:#f0e2ff}

    .stv-tv-progress{
      position:absolute;left:0;right:0;bottom:0;height:3.5px;z-index:4;
      background:rgba(0,0,0,.55);
    }
    .stv-tv-progress>i{display:block;height:100%;background:var(--tv-gold)}

    .stv-tv-tile-title{
      padding:8px 3px 0;font:600 13px/1.22 var(--tv-sans);color:var(--tv-ink-soft);
      display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2;overflow:hidden;
    }
    .stv-tv-tile-sub{
      padding:2px 3px 0;font:500 11px/1.2 var(--tv-sans);color:var(--tv-muted);
      white-space:nowrap;overflow:hidden;text-overflow:ellipsis;
      font-variant-numeric:tabular-nums;
    }
    .stv-tv-tile.is-focused .stv-tv-poster-wrap{
      outline:3.5px solid var(--tv-gold);outline-offset:4px;
      border-color:rgba(255,255,255,.4);
    }
    .stv-tv-tile.is-focused .stv-tv-tile-title{color:#fff;font-weight:700}

    /* Archive cards row */
    .stv-tv-archive-card{
      flex:0 0 220px;width:220px;padding:16px 18px;
      border-radius:8px;border:1px solid var(--tv-line);
      background:var(--tv-surface);color:var(--tv-ink);
      text-align:left;cursor:pointer;outline:none;
    }
    .stv-tv-archive-card.is-current{border-color:var(--tv-gold-line);background:rgba(223,184,113,.09)}
    .stv-tv-archive-card.is-focused{
      outline:3px solid var(--tv-gold);outline-offset:3px;background:var(--tv-surface-2);
    }
    .stv-tv-archive-week{font:700 11px/1 var(--tv-sans);letter-spacing:.12em;text-transform:uppercase;color:var(--tv-gold)}
    .stv-tv-archive-range{margin:7px 0 6px;font:700 16px/1.2 var(--tv-serif);color:var(--tv-ink)}
    .stv-tv-archive-hero{font:500 12px/1.3 var(--tv-sans);color:var(--tv-muted)}

    /* Empty state */
    .stv-tv-empty{
      margin:24px 44px;padding:24px 28px;border-radius:10px;
      border:1px solid var(--tv-line);background:var(--tv-surface);
      max-width:640px;
    }
    .stv-tv-empty h3{margin:0 0 8px;font:700 20px/1.2 var(--tv-serif);color:var(--tv-ink)}
    .stv-tv-empty p{margin:0;font:400 14px/1.5 var(--tv-sans);color:var(--tv-ink-soft)}

    /* Action Detail Modal */
    .stv-tv-modal-backdrop{
      position:fixed;inset:0;z-index:100;
      background:rgba(6,8,12,.82);
      display:none;align-items:center;justify-content:center;
      padding:32px 48px;
    }
    .stv-tv-modal-backdrop.is-open{display:flex}
    .stv-tv-modal{
      width:min(920px,100%);max-height:86vh;
      background:#12161f;border:1px solid rgba(246,241,231,.18);
      border-radius:12px;padding:28px 32px;
      display:grid;grid-template-columns:190px minmax(0,1fr);gap:28px;
      box-shadow:0 28px 70px rgba(0,0,0,.72);
      overflow:hidden;
    }
    .stv-tv-modal-poster{
      width:190px;aspect-ratio:2/3;border-radius:8px;overflow:hidden;
      background:var(--tv-surface-2);border:1px solid rgba(255,255,255,.14);
    }
    .stv-tv-modal-poster img{width:100%;height:100%;object-fit:cover;display:block}
    .stv-tv-modal-body{display:flex;flex-direction:column;min-width:0}
    .stv-tv-modal-kicker{font:700 11px/1.2 var(--tv-sans);letter-spacing:.12em;text-transform:uppercase;color:var(--tv-gold);margin-bottom:6px}
    .stv-tv-modal-title{margin:0 0 8px;font:700 28px/1.1 var(--tv-serif);color:var(--tv-ink)}
    .stv-tv-modal-meta{font:500 13.5px/1.4 var(--tv-sans);color:var(--tv-ink-soft);margin-bottom:10px;font-variant-numeric:tabular-nums}
    .stv-tv-modal-badges{display:flex;flex-wrap:wrap;gap:7px;margin-bottom:14px}
    .stv-tv-modal-desc{
      font:400 15px/1.55 var(--tv-serif);color:#eae4d9;
      margin:0 0 18px;max-height:210px;overflow:auto;
    }
    .stv-tv-modal-diag{font:500 12px/1.4 var(--tv-sans);color:var(--tv-amber-ink);margin:0 0 12px}
    .stv-tv-modal-actions{display:flex;flex-wrap:wrap;gap:10px;margin-top:auto}
    .stv-tv-btn{
      appearance:none;border-radius:7px;padding:11px 18px;
      font:700 13.5px/1.15 var(--tv-sans);cursor:pointer;outline:none;
      border:1px solid var(--tv-line);background:rgba(255,255,255,.07);color:var(--tv-ink);
    }
    .stv-tv-btn.primary{
      background:var(--tv-emerald-bg);border-color:rgba(70,188,128,.7);color:var(--tv-emerald-ink);
    }
    .stv-tv-btn.gold{
      background:var(--tv-gold-soft);border-color:var(--tv-gold-line);color:#f6dfad;
    }
    .stv-tv-btn.is-focused{
      background:var(--tv-gold)!important;color:#12100c!important;border-color:var(--tv-gold)!important;
      outline:3px solid #fff;outline-offset:2px;
    }

    @media(max-width:1280px){
      .stv-tv-header{padding:8px 26px}
      .stv-tv-hero-inner{padding:16px 26px 14px}
      .stv-tv-rail-head{padding:0 26px 8px}
      .stv-tv-rail-track{padding:8px 26px 12px;gap:13px}
      .stv-tv-tile{flex:0 0 132px;width:132px;min-width:132px}
      .stv-tv-hero-poster-card{width:122px}
    }
  `;
  document.head.append(style);

  // Poster paths copied into the site (assets/posters/…) are relative to its root.
  const siteUrl=(u,base)=>{try{return u&&!/^(?:[a-z][a-z0-9+.-]*:|\/\/)/i.test(u)?new URL(u,base).href:u}catch{return u}};
  const siteImages=(data,url)=>{
    const base=new URL('../',url||new URL('../../data/works.json',location.href));
    for(const w of data?.works||[]){
      if(w?.image)w.image=siteUrl(w.image,base);
      if(Array.isArray(w?.image_fallbacks))w.image_fallbacks=w.image_fallbacks.map(u=>siteUrl(u,base));
    }
    return data;
  };
  // A site copy (image_remote set) goes first when the card shows its remote original.
  const preferCopy=(w,list)=>w?.image_remote&&w.image&&(!list[0]||list[0]===w.image_remote)?[w.image,...list]:list;
  const worksPromise=fetch('../../data/works.json',{cache:'no-store'}).then(r=>r.ok?r.json().then(d=>siteImages(d,r.url)):{works:[]}).catch(()=>({works:[]}));
  const linksPromise=fetch('../../data/links.json',{cache:'no-store'}).then(r=>r.ok?r.json():{links:{}}).catch(()=>({links:{}}));
  const manifestPromise=fetch('../../data/manifest.json',{cache:'no-store'}).then(r=>r.ok?r.json():{weeks:[]}).catch(()=>({weeks:[]}));

  // Matches belong to the current native account/session only. Never restore
  // UUIDs belonging to another server or user from shared WebView storage.
  const cache={};
  const writeCache=()=>{};
  const sessionId=String(Date.now())+'-'+Math.random().toString(36).slice(2);

  let models=[],rows=[],personalizedRows=[],current=null,works=new Map(),links=new Map(),manifestData={weeks:[]};
  let privateUploadModels=[],watchlistMap=new Map(),personalSignals={wishes:new Set(),rated:new Map(),favoriteDirectors:new Set()};
  let appUpdateInfo=null;
  let libraryReady=false,libraryFailed=false,libraryCount=0,quickInflight=0,deepInflight=0;
  let lastNavigationAt=0,quickTimer=null,deepTimer=null,statusRaf=0;
  let lastStatusHtml='';
  let activeTab='ce-soir';
  let activeFilter='all'; // all | short | high | missing
  let focusZone='rails'; // nav | rails | modal
  let focusedNavIndex=0;
  let focusedRailIndex=0;
  let focusedModalIndex=0;
  const railMemory=new Map();
  let visibleRails=[];
  let navButtons=[];
  let modalButtons=[];
  let modalModel=null;

  const posterModels=new WeakMap();
  let posterObserver=null;
  const quickQueue=[];
  const deepQueue=[];
  const deepActive=new Set();
  const pendingLookups=new Map();
  const wireRequests=new Map();
  let requestSequence=0;
  const byKey=new Map();

  const titleOf=el=>{
    if(el.matches('tr'))return clean(el.querySelector('.prog')?.childNodes?.[0]?.textContent||el.querySelector('.prog')?.textContent);
    return clean(el.dataset.title||el.querySelector('h3')?.textContent||'');
  };
  const metaTexts=el=>{
    const out=[];
    el.querySelectorAll('.work-meta,.meta2,.torrent-meta,.slot,.where,.service,.rel-date,.deadline').forEach(x=>{
      const t=clean(x.textContent);if(t&&!out.includes(t))out.push(t);
    });
    return out;
  };
  const descOf=el=>{
    const out=[];
    el.querySelectorAll('p,.reason,.why2,.interest,.why-release').forEach(x=>{
      const clone=x.cloneNode(true);
      clone.querySelectorAll?.('a,button,.program-actions,.ratings,.jellyfin-actions,.seen-btn,.save').forEach(n=>n.remove());
      const t=clean(clone.textContent);
      if(t&&t.length>20&&!out.includes(t))out.push(t);
    });
    return out.join(' ');
  };
  const ratingLabels=window.SelectionTVRatingFormat.labels;
  const ratingsOf=(el,title)=>{
    const out=[];
    const add=value=>{const t=clean(value).replace(/relevé.*$/i,'').trim();if(t&&!out.includes(t))out.push(t)};
    el.querySelectorAll('.rating-pill').forEach(x=>add(x.textContent));

    const runtime=window.SelectionTVRatings?.[title]||null;
    ratingLabels(runtime).forEach(add);

    const w=works.get(norm(title));
    ratingLabels(w?.ratings).forEach(add);
    return out;
  };

  const parseDurationMinutes=str=>{
    const s=String(str||'');
    const hm=s.match(/(\d+)\s*h\s*(\d{1,2})?/i);
    if(hm)return Number(hm[1])*60+(Number(hm[2])||0);
    const m=s.match(/(\d{2,3})\s*min/i);
    if(m)return Number(m[1]);
    return 0;
  };
  const posterCandidatesOf=(el,title)=>{
    const w=works.get(norm(title))||{};
    const source=imageOf(el);
    const fromResolver=window.SelectionTVImageSources?.(title,source?[source]:[])||[];
    return [...new Set(preferCopy(w,[
      ...fromResolver,
      source,
      w.image,
      ...(w.image_fallbacks||[])
    ].filter(Boolean)))];
  };
  const imageOf=el=>{
    const img=el.querySelector('img');
    return img?.currentSrc||img?.getAttribute('src')||img?.getAttribute('data-tv-src')||'';
  };
  const prettyHeading=s=>{
    let t=clean(s).replace(/\s*—\s*/g,' : ');
    // Soften ALL-CAPS French day headings into calm editorial title case
    t=t.replace(/\b(LUNDI|MARDI|MERCREDI|JEUDI|VENDREDI|SAMEDI|DIMANCHE)\b/g,m=>m[0]+m.slice(1).toLowerCase());
    t=t.replace(/\b(JANVIER|FÉVRIER|FEVRIER|MARS|AVRIL|MAI|JUIN|JUILLET|AOÛT|AOUT|SEPTEMBRE|OCTOBRE|NOVEMBRE|DÉCEMBRE|DECEMBRE)\b/g,m=>m.toLowerCase());
    return t;
  };
  const groupTitle=page=>{
    const h=page?.querySelector('.h1,.grid-title,h2');
    if(h&&clean(h.textContent))return prettyHeading(h.textContent);
    const top=page?.querySelector('.topbar');
    if(top){
      const clone=top.cloneNode(true);
      clone.querySelectorAll('.issue').forEach(x=>x.remove());
      const t=clean(clone.textContent);if(t)return prettyHeading(t);
    }
    return 'Sélection';
  };
  const yearFor=(el,title)=>{
    const w=works.get(norm(title));
    if(w?.year)return String(w.year);
    const text=metaTexts(el).join(' ');
    return text.match(/\b(19|20)\d{2}\b/)?.[0]||'';
  };
  const idsFor=title=>{
    const l=links.get(norm(title))||{};
    return {
      imdbId:String(l.imdb||'').match(/\/title\/(tt\d+)/i)?.[1]||'',
      tmdbId:String(l.tmdb||'').match(/\/movie\/(\d+)/i)?.[1]||''
    };
  };
  const cacheKeyFor=(title,year,ids)=>{
    if(ids.imdbId)return sessionId+'|imdb:'+ids.imdbId.toLowerCase();
    if(ids.tmdbId)return sessionId+'|tmdb:'+ids.tmdbId;
    return sessionId+'|title:'+norm(title)+'|'+year;
  };

  const formatDuration=mins=>{
    if(!mins||mins<=0)return '';
    const h=Math.floor(mins/60),m=mins%60;
    return h>0?`${h} h ${String(m).padStart(2,'0')}`:`${m} min`;
  };
  const formatEndTime=mins=>{
    if(!mins||mins<=0)return '';
    const end=new Date(Date.now()+mins*60000);
    return `Finit à ${String(end.getHours()).padStart(2,'0')} h ${String(end.getMinutes()).padStart(2,'0')}`;
  };
  const bestScoreOutOf10=model=>{
    let best=0;
    for(const r of model.ratings||[]){
      const m10=String(r).match(/(\d+(?:[.,]\d+)?)\s*\/\s*10/);
      if(m10)best=Math.max(best,parseFloat(m10[1].replace(',','.')));
      const m5=String(r).match(/(\d+(?:[.,]\d+)?)\s*\/\s*5/);
      if(m5)best=Math.max(best,parseFloat(m5[1].replace(',','.'))*2);
      const mp=String(r).match(/(\d{2,3})\s*%/);
      if(mp)best=Math.max(best,parseFloat(mp[1])/10);
    }
    return best;
  };
  const expiryDaysFrom=text=>{
    const s=String(text||'');
    const m=s.match(/(\d{1,2})\s*(janvier|février|fevrier|mars|avril|mai|juin|juillet|août|aout|septembre|octobre|novembre|décembre|decembre)/i);
    if(!m)return null;
    const months={janvier:0,février:1,fevrier:1,mars:2,avril:3,mai:4,juin:5,juillet:6,août:7,aout:7,septembre:8,octobre:9,novembre:10,décembre:11,decembre:11};
    const now=new Date();
    const target=new Date(now.getFullYear(),months[m[2].toLowerCase()],Number(m[1]),23,59,59);
    if(target.getTime()<now.getTime()-60*86400000)target.setFullYear(target.getFullYear()+1);
    const days=Math.ceil((target.getTime()-now.getTime())/86400000);
    return days>=0&&days<=7?days:null;
  };
  const todayFrenchDay=()=>{
    const map=['dimanche','lundi','mardi','mercredi','jeudi','vendredi','samedi'];
    return map[new Date().getDay()]||'samedi';
  };

  // Watchlist local + server sync
  const loadLocalWatchlist=()=>{
    try{
      const raw=JSON.parse(localStorage.getItem(WATCHLIST_STORE)||'{}');
      for(const [k,v] of Object.entries(raw||{})){
        if(v&&(v.status||'a-recuperer')==='a-recuperer')watchlistMap.set(norm(v.title||k),v);
      }
    }catch{}
  };
  const saveLocalWatchlist=()=>{
    try{
      const raw=JSON.parse(localStorage.getItem(WATCHLIST_STORE)||'{}');
      for(const [k,v] of Object.entries(raw)){if((v?.status||'a-recuperer')==='a-recuperer')delete raw[k]}
      for(const [k,v] of watchlistMap.entries())raw[k]=v;
      localStorage.setItem(WATCHLIST_STORE,JSON.stringify(raw));
    }catch{}
  };
  const isWatchlisted=model=>watchlistMap.has(norm(model?.title||''));
  const toggleWatchlist=model=>{
    if(!model)return;
    const key=norm(model.title);
    const willAdd=!watchlistMap.has(key);
    const entry={
      key,title:model.title,year:model.year||'',imdbId:model.imdbId||'',
      context:model.meta?.[0]||'Sélection TV',badge:model.isPrivateUpload?'UPLOAD FORUM':'SÉLECTION TV',
      url:model.topicUrl||location.href,added:new Date().toISOString(),status:'a-recuperer'
    };
    if(willAdd)watchlistMap.set(key,entry);
    else watchlistMap.delete(key);
    saveLocalWatchlist();
    if(androidBridgeV5){
      try{window.SelectionTvAndroid?.toggleWatchlist?.(JSON.stringify({action:willAdd?'add':'remove',item:entry}))}catch{}
    }
    updateTile(model);
    if(current===model)renderHero(model);
    if(modalModel===model)renderModal(model);
    renderNavBar();
    if(activeTab==='a-recuperer')renderActiveTab();
  };

  const personalCueFor=model=>{
    if(!model)return null;
    const k=norm(model.title);
    if(personalSignals.wishes.has(k))return {kind:'wish',label:'Envie SensCritique'};
    const rated=personalSignals.rated.get(k);
    if(rated)return {kind:'rated',label:`Noté ${rated.rating}/10 sur SC`+(rated.heart?' ♥':'')};
    const dir=(model.director||'').split(/[,/]/).map(norm).find(d=>d&&personalSignals.favoriteDirectors.has(d));
    if(dir)return {kind:'director',label:'Cinéaste suivi'};
    return null;
  };

  const loadCachedState=model=>{
    const entry=cache[model.key];
    if(!entry)return;
    const age=Date.now()-(Number(entry.savedAt)||0);
    if(entry.found&&entry.itemId&&age<POSITIVE_TTL){
      model.state='found';model.itemId=entry.itemId;model.jellyfinName=entry.name||'';
      model.sessionVerified=false;model.fromPositiveCache=true;
    }else{
      delete cache[model.key];
    }
  };
  const rememberFound=(model,itemId,name)=>{
    model.sessionVerified=true;model.fromPositiveCache=false;
    cache[model.key]={found:true,itemId,name:name||'',savedAt:Date.now()};
    writeCache(cache);
  };
  const rememberMissing=model=>{
    delete cache[model.key];
    writeCache(cache);
  };

  const requestFor=model=>({
    key:model.requestKey||model.key,title:model.title,year:model.year,
    imdbId:model.imdbId,tmdbId:model.tmdbId,
    aliases:model.aliases||[],
    needPlayed:model.fromPool===true
  });
  const commandUrl=model=>{
    const req=requestFor(model);
    const q=new URLSearchParams();
    q.set('key',req.key);q.set('title',req.title);
    if(req.year)q.set('year',req.year);
    if(req.imdbId)q.set('imdbId',req.imdbId);
    if(req.tmdbId)q.set('tmdbId',req.tmdbId);
    if(req.aliases?.length)q.set('aliases',req.aliases.join('\n'));
    return 'selectiontv://open?'+q.toString();
  };

  const updateTile=model=>{
    if(!model?.tile)return;
    const tile=model.tile;
    tile.classList.toggle('is-found',model.state==='found'&&model.played!==true);
    tile.classList.toggle('is-played',model.state==='found'&&model.played===true);

    const bl=tile.querySelector('.stv-tv-badge-bl');
    if(bl){
      if(model.state==='found'&&model.played===true){
        bl.className='stv-tv-badge-bl played';
        bl.textContent='✓ Vu';
      }else if(model.state==='found'){
        bl.className='stv-tv-badge-bl found';
        bl.textContent='▶'+(model.quality?' '+model.quality:'');
      }else if(model.state==='checking'){
        bl.className='stv-tv-badge-bl checking';
        bl.textContent='…';
      }else{
        bl.className='stv-tv-badge-bl hidden';
        bl.textContent='';
      }
    }

    const tr=tile.querySelector('.stv-tv-badge-tr');
    if(tr){
      tr.textContent='';
      const cue=personalCueFor(model);
      if(cue&&cue.kind==='wish'){
        const p=document.createElement('span');p.className='stv-tv-mini-pill wish';p.textContent='★ Envie';tr.append(p);
      }else if(cue&&cue.kind==='director'){
        const p=document.createElement('span');p.className='stv-tv-mini-pill wish';p.textContent='★ Auteur';tr.append(p);
      }
      if(model.expiryDays!=null&&model.state!=='found'){
        const p=document.createElement('span');p.className='stv-tv-mini-pill expire';
        p.textContent=model.expiryDays===0?'Dernier jour':`J-${model.expiryDays}`;
        tr.append(p);
      }
      if(isWatchlisted(model)){
        const p=document.createElement('span');p.className='stv-tv-mini-pill saved';p.textContent='À récupérer';tr.append(p);
      }
      if(model.isReserve){
        const p=document.createElement('span');p.className='stv-tv-mini-pill reserve stv-tv-reserve-tag';p.textContent='Réserve';tr.append(p);
      }
    }

    const wrap=tile.querySelector('.stv-tv-poster-wrap');
    let prog=wrap?.querySelector('.stv-tv-progress');
    if(model.playbackPositionMinutes>0&&model.runTimeMinutes>0){
      const pct=Math.max(4,Math.min(96,Math.round((model.playbackPositionMinutes/model.runTimeMinutes)*100)));
      if(!prog){prog=document.createElement('div');prog.className='stv-tv-progress';prog.innerHTML='<i></i>';wrap.append(prog)}
      prog.firstElementChild.style.width=pct+'%';
    }else if(prog){
      prog.remove();
    }

    if(current===model)renderHero(model);
    if(modalModel===model)renderModal(model);
  };

  const renderHero=model=>{
    const hero=document.querySelector('.stv-tv-hero');if(!hero||!model)return;
    const art=hero.querySelector('.stv-tv-hero-art');
    const posterCard=hero.querySelector('.stv-tv-hero-poster-card');
    const artUrl=model.backdropUrl||model.loadedPoster||model.imageCandidates?.[0]||'';
    art.style.backgroundImage=artUrl?`url("${String(artUrl).replace(/"/g,'\\"')}")`:'none';
    const posterUrl=model.loadedPoster||model.imageCandidates?.[0]||'';
    if(posterUrl){
      posterCard.classList.add('has-img');
      const img=posterCard.querySelector('img');
      if(img.getAttribute('src')!==posterUrl){img.referrerPolicy='no-referrer';img.src=posterUrl}
    }else{
      posterCard.classList.remove('has-img');
    }

    const kicker=hero.querySelector('.stv-tv-hero-kicker');
    kicker.textContent='';
    const rowTitle=document.createElement('span');
    rowTitle.textContent=model.rowTitle||model.row?.title||'Sélection TV';
    kicker.append(rowTitle);
    const cue=personalCueFor(model);
    if(cue){
      const c=document.createElement('span');
      c.className='stv-tv-chip gold';c.textContent='★ '+cue.label;
      kicker.append(c);
    }
    if(model.expiryDays!=null){
      const c=document.createElement('span');
      if(model.state==='found'){c.className='stv-tv-chip emerald';c.textContent='Déjà sécurisé dans Jellyfin'}
      else{c.className='stv-tv-chip amber';c.textContent=model.expiryDays===0?'Expire aujourd’hui':`Expire dans ${model.expiryDays} j`}
      kicker.append(c);
    }
    if(model.isReserve){
      const c=document.createElement('span');c.className='stv-tv-chip muted';c.textContent='Choix de réserve';kicker.append(c);
    }

    hero.querySelector('.stv-tv-hero-title').textContent=model.title;

    const metaBox=hero.querySelector('.stv-tv-hero-meta');
    metaBox.textContent='';
    const mins=model.runTimeMinutes||model.durationMinutes||0;
    const metaParts=[...model.meta.slice(0,2)];
    if(mins>0&&!metaParts.some(x=>/\d+\s*h|\d+\s*min/i.test(x)))metaParts.push(formatDuration(mins));
    const metaSpan=document.createElement('span');
    metaSpan.textContent=metaParts.filter(Boolean).join(' · ');
    metaBox.append(metaSpan);
    if(mins>0){
      const endSpan=document.createElement('span');
      endSpan.className='stv-tv-hero-endtime';
      endSpan.textContent='· '+formatEndTime(mins);
      metaBox.append(endSpan);
    }

    const badges=hero.querySelector('.stv-tv-hero-badges');
    badges.textContent='';
    if(model.state==='found'){
      const b=document.createElement('span');
      b.className='stv-tv-chip '+(model.played===true?'muted':'emerald');
      b.textContent=model.played===true?'✓ Déjà vu dans Jellyfin':'▶ Prêt dans Jellyfin';
      badges.append(b);
      if(model.quality){
        const q=document.createElement('span');q.className='stv-tv-chip gold';q.textContent=model.quality;badges.append(q);
      }
      if(model.playbackPositionMinutes>0){
        const r=document.createElement('span');r.className='stv-tv-chip gold';
        r.textContent=`Reprendre à ${formatDuration(model.playbackPositionMinutes)}`;badges.append(r);
      }
    }else if(model.state==='checking'){
      const b=document.createElement('span');b.className='stv-tv-chip gold';b.textContent='Vérification Jellyfin…';badges.append(b);
    }else if(model.state==='missing'){
      const b=document.createElement('span');b.className='stv-tv-chip muted';b.textContent='Absent de Jellyfin';badges.append(b);
    }
    for(const r of model.ratings||[]){
      const b=document.createElement('span');b.className='stv-tv-chip';b.textContent=r;badges.append(b);
    }
    if(isWatchlisted(model)){
      const b=document.createElement('span');b.className='stv-tv-chip gold';b.textContent='✓ À récupérer';badges.append(b);
    }

    hero.querySelector('.stv-tv-hero-desc').textContent=model.description||'Aucune note critique supplémentaire pour ce titre.';

    const foot=hero.querySelector('.stv-tv-hero-foot');
    foot.innerHTML=model.debug
      ? `<span>${model.debug}</span>`
      : model.state==='found'
        ? '<span><strong>OK</strong> : lecture &amp; actions</span><span><strong>↑</strong> Onglets</span><span><strong>← →</strong> Parcourir</span>'
        : '<span><strong>OK</strong> : détails, bande-annonce &amp; À récupérer</span><span><strong>↑</strong> Onglets</span>';
  };

  const renderStatus=()=>{
    const el=document.querySelector('.stv-tv-statusbar');if(!el)return;
    const statusModels=models.filter(x=>!x.isReserve&&!x.isPrivateUpload);
    const checking=statusModels.filter(x=>x.state==='checking').length;
    let html='';let cls='stv-tv-sync stv-tv-statusbar';
    if(!androidBridgeCompatible&&detectedAndroidProtocol>0){
      cls+=' is-warn';
      html='<span class="stv-tv-sync-dot"></span><span>Mise à jour APK recommandée</span>';
    }else if(appUpdateInfo?.available){
      cls+=' is-warn';
      html='<span class="stv-tv-sync-dot"></span><span>Nouvelle APK disponible</span>';
    }else if(libraryFailed){
      cls+=' is-warn';
      html='<span class="stv-tv-sync-dot"></span><span>Jellyfin · index indisponible, recherche directe active</span>';
    }else if(!libraryReady&&detectedAndroidProtocol>0){
      html=`<span class="stv-tv-sync-dot"></span><span>Synchronisation Jellyfin${libraryCount?' · '+libraryCount:''}…</span>`;
    }else if(checking>0){
      html=`<span class="stv-tv-sync-dot"></span><span>Vérification (${checking})…</span>`;
    }else{
      cls+=' is-hidden';
    }
    if(html===lastStatusHtml&&el.className===cls)return;
    lastStatusHtml=html;
    el.className=cls;
    el.innerHTML=html;
  };
  const scheduleStatus=()=>{
    if(statusRaf)return;
    statusRaf=requestAnimationFrame(()=>{statusRaf=0;renderStatus()});
  };

  // Actions
  const directOpenJellyfin=model=>{
    model.refreshAfterOpen=true;
    if(model.state==='found'&&model.itemId&&model.sessionVerified){
      try{window.SelectionTvAndroid?.openItem?.(String(model.itemId));return}catch{}
    }
    model.debug='';
    model.state='checking';updateTile(model);scheduleStatus();
    beginPending(model,'manual',26000);
    try{
      if(window.SelectionTvAndroid?.lookupAndOpen){
        window.SelectionTvAndroid.lookupAndOpen(JSON.stringify(requestFor(model)));
        return;
      }
    }catch{}
    location.href=commandUrl(model);
  };
  const directPlayJellyfin=(model,resume=true)=>{
    if(!model)return;
    model.refreshAfterOpen=true;
    if(androidBridgeV5&&model.itemId&&window.SelectionTvAndroid?.playItem){
      try{
        closeModal();
        window.SelectionTvAndroid.playItem(String(model.itemId),Boolean(resume));
        return;
      }catch{}
    }
    directOpenJellyfin(model);
  };
  const togglePlayedJellyfin=model=>{
    if(!model||!model.itemId)return;
    const next=!model.played;
    model.played=next;
    updateTile(model);
    if(androidBridgeV5&&window.SelectionTvAndroid?.setPlayed){
      try{window.SelectionTvAndroid.setPlayed(String(model.itemId),Boolean(next))}catch{}
    }
    refreshPersonalizedRows();
    if(activeTab==='jellyfin')renderActiveTab();
  };
  const launchTrailer=model=>{
    if(!model)return;
    const q=encodeURIComponent(`${model.title} ${model.year||''} bande annonce trailer`.trim());
    const ytUrl='https://www.youtube.com/results?search_query='+q;
    if(androidBridgeV5&&window.SelectionTvAndroid?.openTrailer){
      try{window.SelectionTvAndroid.openTrailer(ytUrl);return}catch{}
    }
    window.open(ytUrl,'_blank','noopener');
  };

  // Modal
  const syncBackTrap=()=>{
    try{window.SelectionTvAndroid?.setBackTrap?.(focusZone==='modal'||activeTab!=='ce-soir')}catch{}
  };
  const closeModal=()=>{
    const backdrop=document.querySelector('.stv-tv-modal-backdrop');
    if(backdrop)backdrop.classList.remove('is-open');
    modalModel=null;modalButtons=[];
    focusZone='rails';
    syncBackTrap();
    if(current?.tile?.isConnected)focusTile(current);
  };
  const focusModalButton=idx=>{
    if(!modalButtons.length)return;
    focusedModalIndex=Math.max(0,Math.min(idx,modalButtons.length-1));
    modalButtons.forEach((b,i)=>b.classList.toggle('is-focused',i===focusedModalIndex));
  };
  const renderModal=model=>{
    const backdrop=document.querySelector('.stv-tv-modal-backdrop');
    if(!backdrop||!model)return;
    const posterBox=backdrop.querySelector('.stv-tv-modal-poster');
    const posterUrl=model.loadedPoster||model.imageCandidates?.[0]||'';
    posterBox.innerHTML=posterUrl?`<img src="${posterUrl}" referrerpolicy="no-referrer" alt="">`:`<div class="stv-tv-placeholder">${model.title}</div>`;
    backdrop.querySelector('.stv-tv-modal-kicker').textContent=model.rowTitle||model.row?.title||'Sélection TV';
    backdrop.querySelector('.stv-tv-modal-title').textContent=model.title;
    const mins=model.runTimeMinutes||model.durationMinutes||0;
    const meta=[...model.meta.slice(0,3)];
    if(mins>0)meta.push(formatEndTime(mins));
    backdrop.querySelector('.stv-tv-modal-meta').textContent=meta.filter(Boolean).join(' · ');

    const badges=backdrop.querySelector('.stv-tv-modal-badges');badges.textContent='';
    if(model.state==='found'){
      const b=document.createElement('span');
      b.className='stv-tv-chip '+(model.played?'muted':'emerald');
      b.textContent=model.played?'✓ Vu dans Jellyfin':'▶ Prêt dans Jellyfin';badges.append(b);
      if(model.quality){const q=document.createElement('span');q.className='stv-tv-chip gold';q.textContent=model.quality;badges.append(q)}
    }else if(model.state==='missing'){
      const b=document.createElement('span');b.className='stv-tv-chip muted';b.textContent='Absent de Jellyfin';badges.append(b);
    }
    const cue=personalCueFor(model);
    if(cue){const c=document.createElement('span');c.className='stv-tv-chip gold';c.textContent='★ '+cue.label;badges.append(c)}
    for(const r of model.ratings||[]){const b=document.createElement('span');b.className='stv-tv-chip';b.textContent=r;badges.append(b)}

    backdrop.querySelector('.stv-tv-modal-desc').textContent=model.description||'Aucune note critique disponible.';
    const diag=backdrop.querySelector('.stv-tv-modal-diag');
    diag.textContent=model.debug||'';
    diag.style.display=model.debug?'block':'none';

    const act=backdrop.querySelector('.stv-tv-modal-actions');act.textContent='';
    const btns=[];
    const addBtn=(label,cls,fn)=>{
      const b=document.createElement('button');b.type='button';b.className='stv-tv-btn'+(cls?' '+cls:'');
      b.textContent=label;b.onclick=fn;act.append(b);btns.push(b);
    };
    if(model.state==='found'&&androidBridgeV5){
      const playLabel=model.playbackPositionMinutes>0
        ? `▶ Reprendre (${formatDuration(model.playbackPositionMinutes)})`
        : '▶ Lancer maintenant';
      addBtn(playLabel,'primary',()=>directPlayJellyfin(model,true));
      addBtn('Ouvrir la fiche Jellyfin','',()=>{closeModal();directOpenJellyfin(model)});
    }else if(model.state==='found'){
      addBtn('▶ Ouvrir dans Jellyfin','primary',()=>{closeModal();directOpenJellyfin(model)});
    }else{
      addBtn('Rechercher dans Jellyfin','gold',()=>directOpenJellyfin(model));
    }
    addBtn('Bande-annonce','',()=>launchTrailer(model));
    if(model.state==='found'&&model.itemId&&androidBridgeV5){
      addBtn(model.played?'Marquer non vu':'✓ Marquer comme vu','',()=>togglePlayedJellyfin(model));
    }
    addBtn(isWatchlisted(model)?'✓ Dans À récupérer':'＋ À récupérer','',()=>toggleWatchlist(model));
    addBtn('Fermer','',closeModal);

    modalButtons=btns;
    focusModalButton(Math.min(focusedModalIndex,btns.length-1));
  };
  const openModal=model=>{
    if(!model)return;
    modalModel=model;
    focusedModalIndex=0;
    focusZone='modal';
    const backdrop=document.querySelector('.stv-tv-modal-backdrop');
    renderModal(model);
    backdrop?.classList.add('is-open');
    syncBackTrap();
  };

  // Focus & scrolling
  const clearAllFocus=()=>{
    document.querySelectorAll('.is-focused').forEach(el=>el.classList.remove('is-focused'));
  };
  const focusNav=idx=>{
    if(!navButtons.length)return;
    clearAllFocus();
    focusZone='nav';
    focusedNavIndex=Math.max(0,Math.min(idx,navButtons.length-1));
    navButtons[focusedNavIndex].classList.add('is-focused');
  };
  const focusTile=(model,railIdx=null)=>{
    if(!model)return;
    clearAllFocus();
    focusZone='rails';
    if(railIdx!==null)focusedRailIndex=railIdx;
    else{
      const foundIdx=visibleRails.findIndex(r=>r.items.includes(model));
      if(foundIdx!==-1)focusedRailIndex=foundIdx;
    }
    const rail=visibleRails[focusedRailIndex];
    if(rail){
      const itemIdx=rail.items.indexOf(model);
      if(itemIdx!==-1)railMemory.set(rail.id,itemIdx);
    }
    current=model;
    const tile=model.tile;
    if(tile){
      tile.classList.add('is-focused');
      try{tile.focus({preventScroll:true})}catch{try{tile.focus()}catch{}}
      const track=tile.closest('.stv-tv-rail-track');
      if(track){
        const targetLeft=tile.offsetLeft-(track.clientWidth/2)+(tile.offsetWidth/2);
        track.scrollLeft=Math.max(0,Math.round(targetLeft));
      }
      const section=tile.closest('.stv-tv-rail');
      if(section){
        const hero=document.querySelector('.stv-tv-hero');
        const topOffset=(hero?.getBoundingClientRect().bottom||360)+12;
        const r=section.getBoundingClientRect();
        if(r.top<topOffset)window.scrollBy(0,Math.round(r.top-topOffset));
        else if(r.bottom>window.innerHeight-20)window.scrollBy(0,Math.round(r.bottom-(window.innerHeight-20)));
      }
    }
    if(model.isArchiveCard){
      renderHero({
        title:`Sélection TV · ${model.short||model.week}`,
        rowTitle:'Archives des numéros',
        meta:[model.range||'',model.page_count?`${model.page_count} pages`:''].filter(Boolean),
        ratings:[],
        description:model.hero_title?`À la une de ce numéro : ${model.hero_title} (${model.hero_meta||''}). Appuyez sur OK pour charger cette semaine.`:'Appuyez sur OK pour charger ce numéro précédent.',
        imageCandidates:model.hero_image?[model.hero_image]:[],
        state:'unknown'
      });
    }else{
      ensurePosterLoaded(model);
      renderHero(model);
    }
  };

  const surprisePick=()=>{
    const pool=models.filter(m=>!m.isReserve&&!m.isArchiveCard&&m.state==='found'&&m.played!==true);
    const candidates=pool.length?pool:models.filter(m=>!m.isReserve&&!m.isArchiveCard&&m.played!==true);
    if(!candidates.length)return;
    const high=candidates.filter(m=>bestScoreOutOf10(m)>=7.2);
    const source=high.length?high:candidates;
    const picked=source[Math.floor(Math.random()*source.length)];
    current=picked;
    renderHero(picked);
    openModal(picked);
  };

  const cycleFilter=()=>{
    const order=['all','short','high','missing'];
    activeFilter=order[(order.indexOf(activeFilter)+1)%order.length];
    renderNavBar();
    renderActiveTab();
  };
  const filterLabel=()=>{
    if(activeFilter==='short')return 'Filtre : < 1 h 45';
    if(activeFilter==='high')return 'Filtre : ≥ 7,5';
    if(activeFilter==='missing')return 'Filtre : Manquants';
    return 'Filtre : Tous';
  };
  const passesFilter=m=>{
    if(m.isArchiveCard)return true;
    if(activeFilter==='short'){
      const mins=m.runTimeMinutes||m.durationMinutes||0;
      return mins>0&&mins<=105;
    }
    if(activeFilter==='high')return bestScoreOutOf10(m)>=7.5;
    if(activeFilter==='missing')return m.state!=='found';
    return true;
  };

  const tabDefinitions=()=>{
    const readyCount=new Set(models.filter(m=>!m.isReserve&&m.state==='found'&&m.played!==true).map(m=>m.titleKey||norm(m.title))).size;
    const tabs=[
      {id:'ce-soir',label:'Ce soir'},
      {id:'jellyfin',label:'Jellyfin',count:readyCount||null},
      {id:'semaine',label:'Semaine'},
      {id:'plateformes',label:'Replay'},
    ];
    if(androidBridgeV5||privateUploadModels.length){
      tabs.push({id:'uploads',label:'Uploads',count:privateUploadModels.length||null});
    }
    tabs.push({id:'a-recuperer',label:'À récupérer',count:watchlistMap.size||null});
    tabs.push({id:'archives',label:'Archives'});
    return tabs;
  };

  const renderNavBar=()=>{
    const tabsEl=document.querySelector('.stv-tv-tabs');
    const toolsEl=document.querySelector('.stv-tv-tools');
    if(!tabsEl||!toolsEl)return;
    const wasNavFocused=focusZone==='nav';
    tabsEl.textContent='';
    toolsEl.textContent='';
    const nextNav=[];
    for(const t of tabDefinitions()){
      const b=document.createElement('button');b.type='button';
      b.className='stv-tv-tab'+(activeTab===t.id?' is-active':'');
      b.textContent=t.label;
      if(t.count){
        const c=document.createElement('span');c.className='stv-tv-tab-count';c.textContent=String(t.count);b.append(c);
      }
      b.onclick=()=>{activeTab=t.id;renderNavBar();renderActiveTab();if(visibleRails[0]?.items?.[0])focusTile(visibleRails[0].items[0],0)};
      tabsEl.append(b);nextNav.push(b);
    }
    const filterBtn=document.createElement('button');filterBtn.type='button';
    filterBtn.className='stv-tv-tool'+(activeFilter!=='all'?' is-active':'');
    filterBtn.textContent=filterLabel();
    filterBtn.onclick=cycleFilter;
    toolsEl.append(filterBtn);nextNav.push(filterBtn);

    const surpBtn=document.createElement('button');surpBtn.type='button';
    surpBtn.className='stv-tv-tool';
    surpBtn.textContent='Surprends-moi';
    surpBtn.onclick=surprisePick;
    toolsEl.append(surpBtn);nextNav.push(surpBtn);

    if(appUpdateInfo?.available){
      const updBtn=document.createElement('button');updBtn.type='button';
      updBtn.className='stv-tv-tool is-active';
      updBtn.textContent='Mettre à jour APK';
      updBtn.onclick=()=>{try{window.SelectionTvAndroid?.openUpdatePage?.()}catch{}};
      toolsEl.append(updBtn);nextNav.push(updBtn);
    }
    navButtons=nextNav;
    if(wasNavFocused)focusNav(focusedNavIndex);
  };

  const makeTile=model=>{
    if(model.isArchiveCard){
      const b=document.createElement('button');b.type='button';
      b.className='stv-tv-archive-card'+(model.week===window.SELECTION_TV_WEEK_DATA?.week?' is-current':'');
      b.tabIndex=-1;
      b.innerHTML=`<div class="stv-tv-archive-week">${model.short||model.week}</div>`
        +`<div class="stv-tv-archive-range">${model.range||''}</div>`
        +`<div class="stv-tv-archive-hero">${model.hero_title||''}</div>`;
      b.onclick=()=>{
        const target=new URL('../../'+model.path,location.href);
        target.searchParams.set('tv','1');
        location.href=target.href;
      };
      model.tile=b;
      return b;
    }
    const b=document.createElement('button');b.type='button';b.className='stv-tv-tile';b.tabIndex=-1;
    const wrap=document.createElement('div');wrap.className='stv-tv-poster-wrap';
    if(model.imageCandidates?.length){
      const img=document.createElement('img');img.className='stv-tv-poster';img.alt='';img.decoding='async';try{img.fetchPriority='low'}catch{}
      wrap.append(img);
      observePoster(img,model);
    }else{
      const p=document.createElement('div');p.className='stv-tv-placeholder';p.textContent=model.title;wrap.append(p);
    }
    const bl=document.createElement('span');bl.className='stv-tv-badge-bl hidden';wrap.append(bl);
    const tr=document.createElement('div');tr.className='stv-tv-badge-tr';wrap.append(tr);
    const title=document.createElement('div');title.className='stv-tv-tile-title';title.textContent=model.title;
    const sub=document.createElement('div');sub.className='stv-tv-tile-sub';
    const subBits=[model.year,model.ratings?.[0]?.replace(/^IMDb\s+/,'IMDb ').replace(/^SensCritique\s+/,'SC ')].filter(Boolean);
    sub.textContent=subBits.join(' · ');
    b.append(wrap,title,sub);
    b.onclick=()=>{
      focusTile(model);
      if(androidBridgeV5)openModal(model);
      else directOpenJellyfin(model);
    };
    b.onfocus=()=>{if(current!==model)focusTile(model)};
    model.tile=b;updateTile(model);
    return b;
  };

  const buildRailsForTab=()=>{
    const dedupe=list=>{
      const seen=new Set();const out=[];
      for(const m of list){
        if(!passesFilter(m))continue;
        const k=m.titleKey||norm(m.title);
        if(seen.has(k))continue;
        seen.add(k);out.push(m);
      }
      return out;
    };
    if(activeTab==='archives'){
      const weeks=(manifestData.weeks||[]).filter(w=>w.status!=='draft').map(w=>({...w,isArchiveCard:true,key:'archive:'+w.week}));
      return [{id:'archives-list',title:'Numéros publiés',sub:`${weeks.length} numéros`,items:weeks}];
    }
    if(activeTab==='uploads'){
      const list=dedupe(privateUploadModels);
      return list.length?[{id:'uploads-24h',title:'Vos Uploads · dernières 24 heures',sub:`${list.length} titres`,items:list}]:[];
    }
    if(activeTab==='a-recuperer'){
      const byNorm=new Map();
      for(const m of [...models,...privateUploadModels])if(!m.isReserve)byNorm.set(norm(m.title),m);
      const saved=[];
      for(const [k,entry] of watchlistMap.entries()){
        const found=byNorm.get(k);
        if(found)saved.push(found);
        else saved.push({
          key:'watch:'+k,titleKey:k,title:entry.title||k,year:entry.year||'',imdbId:entry.imdbId||'',tmdbId:'',
          imageCandidates:[],meta:[entry.context||'À récupérer'].filter(Boolean),ratings:[],
          description:'Titre épinglé dans votre liste À récupérer.',state:'missing',itemId:'',played:null
        });
      }
      return saved.length?[{id:'watchlist',title:'Votre liste À récupérer',sub:`${saved.length} titres synchronisés`,items:saved}]:[];
    }
    if(activeTab==='jellyfin'){
      const ready=dedupe(models.filter(m=>!m.isReserve&&m.state==='found'&&m.played!==true));
      const inProgress=ready.filter(m=>m.playbackPositionMinutes>0);
      const topRated=[...ready].sort((a,b)=>bestScoreOutOf10(b)-bestScoreOutOf10(a)).slice(0,18);
      const out=[];
      if(inProgress.length)out.push({id:'jf-resume',title:'À reprendre sur Jellyfin',sub:`${inProgress.length} en cours`,items:inProgress});
      if(topRated.length)out.push({id:'jf-top',title:'Les mieux notés disponibles chez vous',sub:`${topRated.length} titres`,items:topRated});
      for(const r of rows){
        const items=dedupe((r.activeModels||r.models||[]).filter(m=>m.state==='found'&&m.played!==true));
        if(items.length)out.push({id:'jf-'+r.pageId,title:r.title,sub:`${items.length} prêts`,items});
      }
      return out;
    }
    if(activeTab==='ce-soir'){
      const day=todayFrenchDay();
      const out=[];
      const readyNow=dedupe(models.filter(m=>!m.isReserve&&m.state==='found'&&m.played!==true))
        .sort((a,b)=>bestScoreOutOf10(b)-bestScoreOutOf10(a)).slice(0,14);
      const todayRows=rows.filter(r=>r.pageId.startsWith(day+'-'));
      for(const r of todayRows){
        const items=dedupe(r.activeModels||r.models||[]);
        if(items.length)out.push({id:'tonight-'+r.pageId,title:'Ce soir · '+r.title,sub:`${items.length} choix`,items});
      }
      if(readyNow.length)out.push({id:'tonight-jf',title:'Prêts à lancer sur votre Jellyfin',sub:`${readyNow.length} non vus`,items:readyNow});
      const highlights=rows.filter(r=>/^(rendezvous|avant-disparition)/.test(r.pageId));
      for(const r of highlights){
        const items=dedupe(r.activeModels||r.models||[]);
        if(items.length)out.push({id:'tonight-'+r.pageId,title:r.title,sub:`${items.length} titres`,items});
      }
      if(privateUploadModels.length){
        const u=dedupe(privateUploadModels);
        if(u.length)out.push({id:'tonight-uploads',title:'Vos Uploads · dernières 24 h',sub:`${u.length} récents`,items:u});
      }
      return out;
    }
    if(activeTab==='plateformes'){
      const out=[];
      for(const r of rows){
        if(!/(replay|plateforme|sortie|disparition|radar|torrent)/i.test(r.pageId))continue;
        const items=dedupe(r.activeModels||r.models||[]);
        if(items.length)out.push({id:'plat-'+r.pageId,title:r.title,sub:`${items.length} titres`,items});
      }
      return out;
    }
    // Semaine (full issue)
    const out=[];
    for(const r of rows){
      const items=dedupe(r.activeModels||r.models||[]);
      if(items.length)out.push({id:'week-'+r.pageId,title:r.title,sub:`${items.length} titres`,items});
    }
    return out;
  };

  const renderActiveTab=()=>{
    const container=document.querySelector('.stv-tv-rails');if(!container)return;
    syncBackTrap();
    // Ensure every canonical row keeps a connected grid & section in the DOM
    // so personalized reserves and identity checks stay live across all tabs.
    let canonicalPool=document.getElementById('stvCanonicalRows');
    if(!canonicalPool){
      canonicalPool=document.createElement('div');
      canonicalPool.id='stvCanonicalRows';
      canonicalPool.style.cssText='position:fixed;left:-9999px;top:0;width:1px;height:1px;overflow:hidden;opacity:0;pointer-events:none';
      container.after(canonicalPool);
    }
    for(const r of rows){
      if(!r.grid){
        const sec=document.createElement('section');sec.className='stv-tv-rail';r.section=sec;
        const head=document.createElement('div');head.className='stv-tv-rail-head';
        head.innerHTML=`<h2 class="stv-tv-rail-title">${r.title}</h2><span class="stv-tv-rail-sub"></span>`;
        const track=document.createElement('div');track.className='stv-tv-rail-track';r.grid=track;
        sec.append(head,track);
      }
      const wanted=(r.activeModels||r.models||[]).map(m=>{m.row=r;return m.tile||makeTile(m)});
      if(r.grid.children.length!==wanted.length||wanted.some((el,i)=>r.grid.children[i]!==el)){
        r.grid.replaceChildren(...wanted);
      }
      if(!r.section.isConnected)canonicalPool.append(r.section);
    }

    const rails=buildRailsForTab();
    visibleRails=rails;
    // Move all canonical sections back to pool before placing visible rails.
    for(const r of rows){if(r.section&&r.section.parentNode!==canonicalPool)canonicalPool.append(r.section)}
    container.textContent='';
    if(!rails.length){
      const empty=document.createElement('div');empty.className='stv-tv-empty';
      if(activeTab==='jellyfin'){
        empty.innerHTML='<h3>Aucun titre prêt à lancer avec ce filtre</h3><p>La synchronisation Jellyfin est peut-être en cours, ou retirez le filtre actif en haut à droite.</p>';
      }else if(activeTab==='uploads'){
        empty.innerHTML='<h3>Vos Uploads (24 dernières heures)</h3><p>Aucun upload récent disponible ou le plugin privé Jellyfin n’a pas encore répondu.</p>';
      }else if(activeTab==='a-recuperer'){
        empty.innerHTML='<h3>Votre liste À récupérer est vide</h3><p>Ouvrez la fiche d’un titre absent de Jellyfin avec OK puis choisissez « À récupérer » pour le retrouver sur votre PC.</p>';
      }else{
        empty.innerHTML='<h3>Aucun titre ne correspond au filtre actif</h3><p>Changez le filtre en haut à droite pour afficher toute la sélection.</p>';
      }
      container.append(empty);
      return;
    }

    const usedInVisible=new Set();
    for(const rail of rails){
      const section=document.createElement('section');section.className='stv-tv-rail';
      const head=document.createElement('div');head.className='stv-tv-rail-head';
      head.innerHTML=`<h2 class="stv-tv-rail-title">${rail.title}</h2><span class="stv-tv-rail-sub">${rail.sub||''}</span>`;
      const track=document.createElement('div');track.className='stv-tv-rail-track';
      rail.items.forEach(m=>{
        m.rowTitle=rail.title;
        if(!usedInVisible.has(m)){
          usedInVisible.add(m);
          track.append(m.tile||makeTile(m));
        }else{
          // Secondary appearance in another visible rail gets a lightweight linked tile
          const cloneTile=makeTile({...m,tile:null});
          cloneTile.onclick=()=>{focusTile(m);if(androidBridgeV5)openModal(m);else directOpenJellyfin(m)};
          track.append(cloneTile);
        }
      });
      section.append(head,track);
      container.append(section);
    }

    // Re-attach canonical row grids' missing primary tiles inside their hidden
    // canonical holder ONLY for rows not currently mounted, keeping row.grid valid.
    for(const r of rows){
      if(!r.grid)continue;
      const visibleMatch=rails.find(vr=>vr.id==='week-'+r.pageId||vr.id==='tonight-'+r.pageId||vr.id==='plat-'+r.pageId);
      if(visibleMatch){
        const idx=rails.indexOf(visibleMatch);
        const mountedTrack=container.children[idx]?.querySelector('.stv-tv-rail-track');
        if(mountedTrack)r.grid=mountedTrack;
      }else{
        const wanted=(r.activeModels||r.models||[]).map(m=>m.tile&&!usedInVisible.has(m)?m.tile:makeTile({...m,tile:null}));
        r.grid=r.section.querySelector('.stv-tv-rail-track');
        r.grid.replaceChildren(...wanted);
      }
    }

    if(focusZone==='rails'){
      const idx=rails.findIndex(r=>r.items.includes(current));
      if(idx!==-1)focusTile(current,idx);
      else if(rails[0]?.items?.[0])focusTile(rails[0].items[0],0);
    }
  };

  // Remote navigation
  let navLockedUntil=0;
  window.SelectionTvTvRemote=command=>{
    const now=performance.now();
    if(['left','right','up','down'].includes(command)){
      if(now<navLockedUntil)return true;
      navLockedUntil=now+95;
      lastNavigationAt=Date.now();
    }
    if(command==='back'||command==='escape'){
      if(focusZone==='modal'){closeModal();return true}
      if(focusZone==='nav'&&visibleRails[0]?.items?.[0]){focusTile(visibleRails[0].items[0],0);return true}
      if(activeTab!=='ce-soir'){activeTab='ce-soir';renderNavBar();renderActiveTab();if(visibleRails[0]?.items?.[0])focusTile(visibleRails[0].items[0],0);return true}
      return false;
    }
    if(focusZone==='modal'){
      if(command==='left'||command==='up'){focusModalButton(focusedModalIndex-1);return true}
      if(command==='right'||command==='down'){focusModalButton(focusedModalIndex+1);return true}
      if(command==='activate'||command==='center'||command==='enter'){modalButtons[focusedModalIndex]?.click();return true}
      return true;
    }
    if(focusZone==='nav'){
      if(command==='left'){focusNav(focusedNavIndex-1);return true}
      if(command==='right'){focusNav(focusedNavIndex+1);return true}
      if(command==='down'){
        if(visibleRails.length){
          const rIdx=Math.min(focusedRailIndex,visibleRails.length-1);
          const itemIdx=Math.min(railMemory.get(visibleRails[rIdx].id)||0,visibleRails[rIdx].items.length-1);
          focusTile(visibleRails[rIdx].items[itemIdx],rIdx);
        }
        return true;
      }
      if(command==='activate'||command==='center'||command==='enter'){navButtons[focusedNavIndex]?.click();return true}
      return true;
    }
    // Rails zone
    if(!visibleRails.length){focusNav(0);return true}
    const rail=visibleRails[focusedRailIndex]||visibleRails[0];
    const curIdx=Math.max(0,rail.items.indexOf(current));
    if(command==='left'){
      if(curIdx>0)focusTile(rail.items[curIdx-1],focusedRailIndex);
      return true;
    }
    if(command==='right'){
      if(curIdx<rail.items.length-1)focusTile(rail.items[curIdx+1],focusedRailIndex);
      return true;
    }
    if(command==='up'){
      if(focusedRailIndex>0){
        const nextRail=visibleRails[focusedRailIndex-1];
        const saved=Math.min(railMemory.get(nextRail.id)||curIdx,nextRail.items.length-1);
        focusTile(nextRail.items[saved],focusedRailIndex-1);
      }else{
        const activeTabIdx=Math.max(0,tabDefinitions().findIndex(t=>t.id===activeTab));
        focusNav(activeTabIdx);
      }
      return true;
    }
    if(command==='down'){
      if(focusedRailIndex<visibleRails.length-1){
        const nextRail=visibleRails[focusedRailIndex+1];
        const saved=Math.min(railMemory.get(nextRail.id)||curIdx,nextRail.items.length-1);
        focusTile(nextRail.items[saved],focusedRailIndex+1);
      }
      return true;
    }
    if(command==='activate'||command==='center'||command==='enter'){
      if(current?.isArchiveCard){current.tile?.click();return true}
      if(current)openModal(current);
      else if(visibleRails[0]?.items?.[0])focusTile(visibleRails[0].items[0],0);
      return true;
    }
    if(command==='first'){
      if(visibleRails[0]?.items?.[0])focusTile(visibleRails[0].items[0],0);
      return true;
    }
    return false;
  };
  document.addEventListener('keydown',e=>{
    const map={ArrowLeft:'left',ArrowRight:'right',ArrowUp:'up',ArrowDown:'down',Enter:'activate',' ':'activate',Escape:'back',Backspace:'back'};
    const c=map[e.key];if(!c)return;
    if(window.SelectionTvTvRemote(c)){e.preventDefault();e.stopPropagation()}
  },true);

  const startPosterLoad=(img,model)=>{
    if(!img||img.dataset.loaded==='1')return;
    img.dataset.loaded='1';
    let imageIndex=0;
    img.referrerPolicy='no-referrer';
    const tryImage=()=>{img.src=model.imageCandidates?.[imageIndex]||''};
    img.onload=()=>{
      model.loadedPoster=img.currentSrc||img.src;
      if(current===model)renderHero(model);
    };
    img.onerror=()=>{
      imageIndex++;
      if(imageIndex<(model.imageCandidates?.length||0)){tryImage();return}
      img.remove();
      const p=document.createElement('div');p.className='stv-tv-placeholder';p.textContent=model.title;
      model.tile?.querySelector('.stv-tv-poster-wrap')?.prepend(p);
    };
    tryImage();
  };
  const ensurePosterLoaded=model=>{
    const img=model?.tile?.querySelector('img.stv-tv-poster');
    if(img)startPosterLoad(img,model);
  };
  const observePoster=(img,model)=>{
    posterModels.set(img,model);
    if(!posterObserver){
      if('IntersectionObserver' in window){
        posterObserver=new IntersectionObserver(entries=>{
          for(const entry of entries){
            if(!entry.isIntersecting)continue;
            const m=posterModels.get(entry.target);
            if(m)startPosterLoad(entry.target,m);
            posterObserver.unobserve(entry.target);
          }
        },{root:null,rootMargin:'420px 300px',threshold:0.01});
      }else{
        posterObserver={observe:el=>{const m=posterModels.get(el);if(m)startPosterLoad(el,m)},unobserve:()=>{}};
      }
    }
    posterObserver.observe(img);
  };

  const rowSignature=list=>list.map(m=>m.key).join('|');
  const renderRowModels=(row,next)=>{
    if(!row)return;
    if(rowSignature(row.activeModels||[])===rowSignature(next))return;
    row.activeModels=[...next];
    renderActiveTab();
    scheduleStatus();
  };
  const refreshPersonalizedRow=(row,claimed=new Set(),primaries=new Set())=>{
    if(detectedAndroidProtocol>0&&!androidBridgeCompatible)return;
    if(!row?.personalized)return;
    const target=Number(row.target||3);
    const selected=[];
    const used=new Set();
    const take=m=>{
      if(!m||used.has(m.titleKey)||claimed.has(m.titleKey)||(m.isReserve&&primaries.has(m.titleKey)))return false;
      selected.push(m);used.add(m.titleKey);return true;
    };

    for(const m of row.baseModels||[]){
      if(m.played===true)continue;
      take(m);
      if(selected.length>=target)break;
    }

    let queued=0;
    if(selected.length<target){
      const sticky=(row.activeModels||[]).filter(m=>m.isReserve);
      for(const m of [...sticky,...(row.reserveModels||[])]){
        if(selected.length>=target)break;
        if(m.played===true)continue;
        if(m.state==='found'&&m.played===false){take(m);continue}
        if(m.state==='missing'&&m.played===false){take(m);continue}
        if(m.played==null&&(m.state==='found'||m.state==='unknown'||m.state==='queued')&&!m._queued&&!m._deepQueued&&queued<2){
          queueQuick(m);queued++;
        }
      }
    }

    if(selected.length<target){
      for(const m of row.baseModels||[]){
        if(selected.length>=target)break;
        take(m);
      }
    }
    selected.forEach(m=>claimed.add(m.titleKey));
    renderRowModels(row,selected.slice(0,target));
  };
  const refreshPersonalizedRows=()=>{
    const families=new Map();
    for(const row of personalizedRows){
      const key=row.family||row.pageId;
      if(!families.has(key))families.set(key,{used:new Set(),primaries:new Set()});
      for(const m of row.baseModels||[])if(m.played!==true)families.get(key).primaries.add(m.titleKey);
    }
    for(const row of personalizedRows){
      const family=families.get(row.family||row.pageId);
      refreshPersonalizedRow(row,family.used,family.primaries);
    }
  };

  const buildShell=()=>{
    const weekData=window.SELECTION_TV_WEEK_DATA||{};
    const shell=document.createElement('main');shell.className='stv-tv-shell';

    const header=document.createElement('header');header.className='stv-tv-header';
    header.innerHTML=`
      <div class="stv-tv-brand">
        <span class="stv-tv-brand-name">Sélection TV</span>
        <span class="stv-tv-brand-week">${clean(weekData.short||weekData.week||'')}</span>
      </div>
      <nav class="stv-tv-tabs" aria-label="Rubriques"></nav>
      <div class="stv-tv-tools"></div>
    `;
    shell.append(header);
    const syncPill=document.createElement('div');
    syncPill.className='stv-tv-sync stv-tv-statusbar is-hidden';
    syncPill.setAttribute('role','status');
    shell.append(syncPill);

    const hero=document.createElement('section');hero.className='stv-tv-hero';
    hero.innerHTML=`
      <div class="stv-tv-hero-art" aria-hidden="true"></div>
      <div class="stv-tv-hero-inner">
        <div class="stv-tv-hero-copy">
          <div>
            <div class="stv-tv-hero-kicker"></div>
            <h1 class="stv-tv-hero-title"></h1>
            <div class="stv-tv-hero-meta"></div>
            <div class="stv-tv-hero-badges"></div>
            <p class="stv-tv-hero-desc"></p>
          </div>
          <div class="stv-tv-hero-foot"></div>
        </div>
        <div class="stv-tv-hero-poster-card"><img alt=""></div>
      </div>
    `;
    shell.append(hero);

    const railsEl=document.createElement('div');railsEl.className='stv-tv-rails';
    shell.append(railsEl);

    const modal=document.createElement('div');modal.className='stv-tv-modal-backdrop';
    modal.innerHTML=`
      <div class="stv-tv-modal" role="dialog" aria-modal="true">
        <div class="stv-tv-modal-poster"></div>
        <div class="stv-tv-modal-body">
          <div class="stv-tv-modal-kicker"></div>
          <h2 class="stv-tv-modal-title"></h2>
          <div class="stv-tv-modal-meta"></div>
          <div class="stv-tv-modal-badges"></div>
          <p class="stv-tv-modal-desc"></p>
          <p class="stv-tv-modal-diag"></p>
          <div class="stv-tv-modal-actions"></div>
        </div>
      </div>
    `;
    modal.onclick=e=>{if(e.target===modal)closeModal()};
    shell.append(modal);

    document.body.append(shell);
    renderNavBar();
    renderStatus();
    renderActiveTab();
    requestAnimationFrame(()=>{
      refreshPersonalizedRows();
      if(visibleRails[0]?.items?.[0])focusTile(visibleRails[0].items[0],0);
    });
    // Keep live "Finit à HH h MM" fresh every minute.
    setInterval(()=>{if(current&&!current.isArchiveCard)renderHero(current)},60000);
  };

  // Lookup scheduling
  const pendingKey=(model,kind)=>model.key+'|'+kind;
  const beginPending=(model,kind,timeoutMs)=>{
    const key=pendingKey(model,kind);
    const previous=pendingLookups.get(key);
    if(previous?.timer){clearTimeout(previous.timer);wireRequests.delete(previous.wireKey)}
    const token={kind,timer:null,wireKey:model.key+'|request:'+String(++requestSequence)};
    model.requestKey=token.wireKey;wireRequests.set(token.wireKey,model);
    token.timer=setTimeout(()=>{
      if(pendingLookups.get(key)!==token)return;
      pendingLookups.delete(key);wireRequests.delete(token.wireKey);
      if(kind==='quick'){
        quickInflight=Math.max(0,quickInflight-1);
        model._queued=false;
        if(model.state!=='found'&&model.state!=='missing')model.state='queued';
        model._deepQueued=false;
        updateTile(model);scheduleStatus();
        queueDeep(model);
        scheduleQuick();
      }else if(kind==='deep'){
        deepActive.delete(model.key);
        deepInflight=Math.max(0,deepInflight-1);
        model._deepQueued=false;
        if(model.state!=='found'&&model.state!=='missing')model.state='unknown';
        updateTile(model);scheduleStatus();
        deepTimer=setTimeout(pumpDeep,80);
      }else if(kind==='manual'){
        if(model.state!=='found'&&model.state!=='missing')model.state='unknown';
        updateTile(model);scheduleStatus();
      }
    },timeoutMs);
    pendingLookups.set(key,token);
  };
  const finishPending=(model,kind)=>{
    const key=pendingKey(model,kind);
    const pending=pendingLookups.get(key);
    if(!pending)return false;
    clearTimeout(pending.timer);
    pendingLookups.delete(key);wireRequests.delete(pending.wireKey);
    return true;
  };

  const queueQuick=(model,force=false)=>{
    if(!androidBridgeCompatible||model._queued||Date.now()<(model.retryAfter||0))return;
    if(!force&&model.state==='found'&&model.sessionVerified&&(!model.fromPool||model.played!==null))return;
    model._queued=true;quickQueue.push(model);pumpQuick();
  };
  const supportsLiveQuick=()=>{
    try{return window.SelectionTvAndroid?.supportsLiveQuick?.()===true}catch{return false}
  };
  const scheduleQuick=(delay=QUICK_PUMP_GAP_MS)=>{
    clearTimeout(quickTimer);
    quickTimer=setTimeout(()=>{quickTimer=null;pumpQuick()},delay);
  };
  const pumpQuick=()=>{
    if(!libraryReady&&!supportsLiveQuick())return;
    const idleFor=Date.now()-lastNavigationAt;
    if(lastNavigationAt&&idleFor<NAVIGATION_QUIET_MS){
      scheduleQuick(NAVIGATION_QUIET_MS-idleFor+20);
      return;
    }
    while(quickInflight<QUICK_CONCURRENCY&&quickQueue.length){
      const model=quickQueue.shift();if(!model)continue;
      const keepCachedBadge=model.state==='found'||model.state==='missing';
      quickInflight++;
      if(!keepCachedBadge){model.state='checking';updateTile(model);scheduleStatus()}
      beginPending(model,'quick',12000);
      try{window.SelectionTvAndroid?.lookupQuick?.(JSON.stringify(requestFor(model)))}
      catch{
        finishPending(model,'quick');
        quickInflight=Math.max(0,quickInflight-1);
        model.state='unknown';updateTile(model);queueDeep(model);
      }
    }
    if(quickInflight===0&&quickQueue.length===0)pumpDeep();
  };

  const queueDeep=model=>{
    if(!model||model.state==='found'||model.state==='missing'||model._deepQueued||deepActive.has(model.key))return;
    model._deepQueued=true;
    model.state='queued';
    updateTile(model);scheduleStatus();
    deepQueue.push(model);
    pumpDeep();
  };
  const pumpDeep=()=>{
    clearTimeout(deepTimer);
    if((!libraryReady&&!libraryFailed)||quickInflight>0||quickQueue.length>0||deepInflight>=DEEP_CONCURRENCY||!deepQueue.length)return;
    const idleFor=Date.now()-lastNavigationAt;
    if(idleFor<1500){
      deepTimer=setTimeout(pumpDeep,1550-idleFor);
      return;
    }
    const model=deepQueue.shift();if(!model)return;
    if(model.state==='found'||model.state==='missing'){deepTimer=setTimeout(pumpDeep,80);return}
    deepInflight++;deepActive.add(model.key);
    model.state='checking';updateTile(model);scheduleStatus();
    beginPending(model,'deep',26000);
    try{window.SelectionTvAndroid?.lookup?.(JSON.stringify(requestFor(model)))}
    catch{
      finishPending(model,'deep');
      deepActive.delete(model.key);deepInflight=Math.max(0,deepInflight-1);
      model._deepQueued=false;
      model.state='unknown';updateTile(model);scheduleStatus();
      deepTimer=setTimeout(pumpDeep,320);
    }
  };

  const applyRichFields=(model,result)=>{
    if(result.quality)model.quality=String(result.quality);
    if(Number(result.runTimeMinutes)>0)model.runTimeMinutes=Number(result.runTimeMinutes);
    if(Number(result.playbackPositionMinutes)>=0)model.playbackPositionMinutes=Number(result.playbackPositionMinutes);
    if(result.backdropUrl)model.backdropUrl=String(result.backdropUrl);
  };

  window.SelectionTvAndroidLibraryReady=count=>{
    libraryReady=true;libraryFailed=false;libraryCount=Number(count)||0;scheduleStatus();
    models.filter(m=>!m.isReserve&&!m.isPrivateUpload).forEach(m=>queueQuick(m));
    refreshPersonalizedRows();
    pumpQuick();
  };
  window.SelectionTvAndroidResult=result=>{
    if(typeof result==='string'){try{result=JSON.parse(result)}catch{return}}
    const model=wireRequests.get(result?.key)||byKey.get(result?.key);if(!model)return;

    if(result.quick){
      model._queued=false;
      if(finishPending(model,'quick'))quickInflight=Math.max(0,quickInflight-1);
    }else{
      model._deepQueued=false;
      if(finishPending(model,'deep')){
        deepActive.delete(model.key);
        deepInflight=Math.max(0,deepInflight-1);
      }
    }

    const wasFound=model.state==='found';
    if(result.error){
      model.retryAfter=Date.now()+60000;
      model.debug=result.quick
        ? ''
        : 'Échec recherche Jellyfin : '+String(result.errorType||result.error||'erreur inconnue');
      if(model.state!=='found'&&model.state!=='missing')model.state='unknown';
      if(result.quick)queueDeep(model);
    }else if(result.found){
      model.debug='';
      model.state='found';model.itemId=result.itemId||'';model.jellyfinName=result.name||'';
      model.played=typeof result.played==='boolean'?result.played:(model.played??null);
      model.sessionVerified=true;
      model.retryAfter=model.played===null?Date.now()+60000:0;
      applyRichFields(model,result);
      rememberFound(model,model.itemId,model.jellyfinName);
    }else if(result.quick){
      if(model.state!=='found'&&model.state!=='missing')model.state='queued';
      queueDeep(model);
    }else{
      model.state='missing';
      model.played=null;
      rememberMissing(model);
    }

    if(Number.isFinite(Number(result.libraryCount)))libraryCount=Number(result.libraryCount);
    updateTile(model);
    if(!wasFound&&model.state==='found'){
      renderNavBar();
      if(activeTab==='jellyfin'||activeTab==='ce-soir')renderActiveTab();
    }
    refreshPersonalizedRows();scheduleStatus();scheduleQuick();deepTimer=setTimeout(pumpDeep,320);
  };
  window.SelectionTvAndroidOpenResult=result=>{
    if(typeof result==='string'){try{result=JSON.parse(result)}catch{return}}
    const model=wireRequests.get(result?.key)||byKey.get(result?.key);if(!model)return;
    finishPending(model,'manual');
    if(result.error){
      model.retryAfter=Date.now()+60000;
      model.debug='Échec recherche Jellyfin : '+String(result.errorType||result.error||'erreur inconnue');
      if(model.state!=='found'&&model.state!=='missing')model.state='unknown';
    }else if(result.found){
      model.debug='';
      model.state='found';model.itemId=result.itemId||'';model.played=typeof result.played==='boolean'?result.played:(model.played??null);
      applyRichFields(model,result);
      rememberFound(model,model.itemId,'');
    }else{
      model.debug=String(result.diagnostic||'aucun candidat renvoyé par Jellyfin');
      model.state='missing';model.played=null;rememberMissing(model);
    }
    updateTile(model);refreshPersonalizedRows();scheduleStatus();
  };

  // APK v5 callbacks: Private Uploads, Watchlist, Personal Signals, Update Check
  window.SelectionTvAndroidPrivateUploads=payload=>{
    if(typeof payload==='string'){try{payload=JSON.parse(payload)}catch{return}}
    const raw=Array.isArray(payload?.items)?payload.items:[];
    privateUploadModels=raw.map((u,idx)=>{
      const title=clean(u.title||u.titleGuess||u.topicTitle||'');
      const w=works.get(norm(title))||{};
      const ratings=ratingLabels({...(w.ratings||{}),...(u.ratings||{})});
      const images=[...new Set([u.image,w.image,...(w.image_fallbacks||[])].filter(Boolean))];
      const m={
        key:'upload:'+idx+':'+norm(title),
        titleKey:norm(title),
        title,
        year:String(u.year||w.year||''),
        director:clean(u.director||u.directorGuess||w.director||''),
        imdbId:String(u.imdbId||''),
        tmdbId:String(u.tmdbId||''),
        aliases:[],
        imageCandidates:images,
        meta:[u.director||u.directorGuess||w.director,u.year||w.year,u.quality,'Upload forum 24 h'].filter(Boolean),
        ratings,
        description:clean(u.overview||u.topicTitle||''),
        state:u.jellyfinItemId?'found':'missing',
        itemId:u.jellyfinItemId||'',
        played:typeof u.played==='boolean'?u.played:null,
        quality:u.quality||'',
        runTimeMinutes:Number(u.runTimeMinutes)||parseDurationMinutes(w.duration),
        playbackPositionMinutes:Number(u.playbackPositionMinutes)||0,
        topicUrl:u.topicUrl||'',
        isPrivateUpload:true,
        sessionVerified:!!u.jellyfinItemId
      };
      byKey.set(m.key,m);
      return m;
    }).filter(m=>m.title);
    renderNavBar();
    if(activeTab==='uploads'||activeTab==='ce-soir')renderActiveTab();
  };

  window.SelectionTvAndroidWatchlist=payload=>{
    if(typeof payload==='string'){try{payload=JSON.parse(payload)}catch{return}}
    const items=Array.isArray(payload?.items)?payload.items:[];
    for(const item of items){
      const k=norm(item.title||item.key||'');
      if(k)watchlistMap.set(k,{...item,key:k,status:'a-recuperer'});
    }
    saveLocalWatchlist();
    models.forEach(updateTile);
    renderNavBar();
    if(activeTab==='a-recuperer')renderActiveTab();
  };

  window.SelectionTvAndroidPersonalSignals=payload=>{
    if(typeof payload==='string'){try{payload=JSON.parse(payload)}catch{return}}
    personalSignals.wishes=new Set((payload?.wishes||[]).map(norm));
    personalSignals.favoriteDirectors=new Set((payload?.favoriteDirectors||[]).map(norm));
    personalSignals.rated=new Map();
    for(const r of payload?.rated||[]){
      if(r?.title)personalSignals.rated.set(norm(r.title),r);
    }
    models.forEach(updateTile);
    if(current&&!current.isArchiveCard)renderHero(current);
  };

  window.SelectionTvAndroidUpdateInfo=payload=>{
    if(typeof payload==='string'){try{payload=JSON.parse(payload)}catch{return}}
    appUpdateInfo=payload||null;
    renderNavBar();
    scheduleStatus();
  };

  loadLocalWatchlist();

  Promise.all([worksPromise,linksPromise,manifestPromise]).then(([wd,ld,md])=>{
    works=new Map((wd.works||[]).filter(w=>w?.title).map(w=>[norm(w.title),w]));
    links=new Map(Object.entries(ld.links||{}).map(([k,v])=>[norm(k),v]));
    manifestData=md||{weeks:[]};

    const originals=[...document.querySelectorAll(SELECTOR)];
    const grouped=new Map();
    originals.forEach(source=>{
      const title=titleOf(source);if(!title)return;
      const year=yearFor(source,title),ids=idsFor(title);
      const key=cacheKeyFor(title,year,ids);
      let model=byKey.get(key);
      const work=works.get(norm(title))||{};
      const sourcePosters=posterCandidatesOf(source,title);
      const sourceRatings=ratingsOf(source,title);
      const sourceMeta=metaTexts(source);
      const catalogueMeta=[work.director||work.creator,work.year,work.country,work.duration,work.genre].filter(Boolean).join(' · ');
      if(catalogueMeta&&!sourceMeta.includes(catalogueMeta))sourceMeta.unshift(catalogueMeta);
      const sourceDescription=descOf(source);
      const durationMinutes=parseDurationMinutes(work.duration||sourceMeta.join(' '));
      const expiryDays=source.classList.contains('expire-card')?expiryDaysFrom(source.textContent):null;

      if(!model){
        model={
          key,titleKey:norm(title),title,year,director:work.director||work.creator||'',
          imdbId:ids.imdbId,tmdbId:ids.tmdbId,
          aliases:Array.isArray(work.aliases)?[...work.aliases]:[],
          imageCandidates:sourcePosters,
          meta:sourceMeta,ratings:sourceRatings,
          description:sourceDescription,durationMinutes,runTimeMinutes:0,playbackPositionMinutes:0,
          quality:'',backdropUrl:'',expiryDays,
          state:'unknown',itemId:'',played:null,source
        };
        loadCachedState(model);
        byKey.set(key,model);models.push(model);
      }else{
        model.aliases=[...new Set([...(model.aliases||[]),...(Array.isArray(work.aliases)?work.aliases:[])])];
        model.imageCandidates=[...new Set([...(model.imageCandidates||[]),...sourcePosters])];
        model.ratings=[...new Set([...(model.ratings||[]),...sourceRatings])];
        if(sourceMeta.length>model.meta.length)model.meta=sourceMeta;
        if(sourceDescription.length>(model.description||'').length)model.description=sourceDescription;
        if(!model.durationMinutes&&durationMinutes)model.durationMinutes=durationMinutes;
        if(model.expiryDays==null&&expiryDays!=null)model.expiryDays=expiryDays;
      }
      const page=source.closest('.page')||document.body;
      if(!model._grouped){
        model._grouped=true;
        if(!grouped.has(page))grouped.set(page,[]);
        grouped.get(page).push(model);
      }
    });

    rows=[...grouped.entries()].map(([page,list])=>({
      page,pageId:page?.id||'',title:groupTitle(page),models:list,activeModels:[...list]
    })).filter(r=>r.models.length);

    const mergedIdentity=title=>({
      ...(works.get(norm(title))?.links||{}),
      ...(links.get(norm(title))||{})
    });
    const strongIdentity=title=>{
      const L=mergedIdentity(title);
      return /^https:\/\/www\.imdb\.com\/(?:fr\/)?title\/tt\d+/i.test(String(L.imdb||''))||
        /^https:\/\/www\.themoviedb\.org\/(?:movie|tv)\/\d+/i.test(String(L.tmdb||''))||
        /^https:\/\/www\.senscritique\.com\/(?:film|serie)\//i.test(String(L.sc||''))||
        /^https:\/\/(?:www\.)?allocine\.fr\//i.test(String(L.allocine||''))||
        (!!L.official&&!/(?:tv-programme\.com|programme-tv\.com|programme-television\.org|linternaute\.com\/television|television\.telerama\.fr)/i.test(String(L.official)));
    };
    const reserveReady=c=>{
      const w=works.get(norm(c.title))||{},r=w.ratings||{};
      const noRating=String(w.ratings_unavailable_reason||'').trim().length>=24;
      if(!w.image||!(w.director||w.creator)||!w.year||(!r.imdb&&!r.senscritique&&!r.sc&&!noRating)||!strongIdentity(c.title))return false;
      if(String(window.SELECTION_TV_WEEK_DATA?.week||'')>='2026-S42'){
        if(!w.country||!w.duration||!w.genre)return false;
        if(String(c.summary||'').trim().length<45||String(c.why||'').trim().length<45)return false;
      }
      return true;
    };
    const poolModel=(c,poolId,isReserve)=>{
      const title=c.title,w=works.get(norm(title))||{},ids=idsFor(title);
      const year=String(w.year||'');
      const base=cacheKeyFor(title,year,ids);
      const key=base+'|pool:'+poolId+':'+String(c.rank||0);
      const ratings=ratingLabels(w.ratings);
      const meta=[w.director||w.creator,w.year,w.country,w.duration,w.genre].filter(Boolean);
      const model={
        key,title,titleKey:norm(title),year,director:w.director||w.creator||'',imdbId:ids.imdbId,tmdbId:ids.tmdbId,
        aliases:Array.isArray(w.aliases)?[...w.aliases]:[],
        imageCandidates:[...new Set(preferCopy(w,[c.image,w.image,...(c.image_fallbacks||[]),...(w.image_fallbacks||[])].filter(Boolean)))],
        meta:[...meta,...(c.release_label?[c.release_label,c.format,c.editor].filter(Boolean):[c.time,c.channel].filter(Boolean))],ratings,
        description:[c.summary,c.why].filter(Boolean).join(' '),
        durationMinutes:parseDurationMinutes(w.duration||''),runTimeMinutes:0,playbackPositionMinutes:0,
        quality:'',backdropUrl:'',expiryDays:null,
        state:'unknown',itemId:'',played:null,source:null,
        isReserve,fromPool:true,poolId,rank:Number(c.rank)||0
      };
      loadCachedState(model);
      byKey.set(key,model);models.push(model);
      return model;
    };

    // The desktop reserve engine lives in seen-filter.js, which is skipped in
    // TV mode. Rebuild each daily selection from the same ranked pool so Fire
    // TV can replace Jellyfin-watched primaries with researched alternatives.
    const pools=window.SELECTION_TV_WEEK_DATA?.personalization?.pools||{};
    for(const [poolId,pool] of Object.entries(pools)){
      if(!['feature','week-card','release-card'].includes(pool.card_type))continue;
      const pageId=pool.page_id||poolId;
      let row=rows.find(r=>r.pageId===pageId);
      if(!row){
        const page=document.getElementById(pageId);
        if(!page)continue;
        row={page,pageId,title:groupTitle(page),models:[],activeModels:[]};
        rows.push(row);
      }
      const target=Number(pool.target||3);
      const prepared=(pool.candidates||[])
        .filter(c=>Number(c.rank)<=target||reserveReady(c))
        .map(c=>poolModel(c,pageId,Number(c.rank)>target));
      const base=prepared.filter(m=>!m.isReserve).sort((a,b)=>a.rank-b.rank).slice(0,target);
      const reserve=prepared.filter(m=>m.isReserve).sort((a,b)=>a.rank-b.rank);
      if(base.length){
        row.models=base;
        row.activeModels=[...base];
        row.baseModels=base;
        row.reserveModels=reserve;
        row.target=target;
        row.family=pageId.replace(/-\d+$/,'');
        row.personalized=reserve.length>0;
        if(row.personalized)personalizedRows.push(row);
      }
    }

    rows.sort((a,b)=>{
      if(!a.page||!b.page)return 0;
      const pos=a.page.compareDocumentPosition(b.page);
      return pos&Node.DOCUMENT_POSITION_FOLLOWING?-1:pos&Node.DOCUMENT_POSITION_PRECEDING?1:0;
    });

    window.SelectionTvAndroidModels=models;
    window.SelectionTvAndroidPersonalizedRows=personalizedRows;
    window.SelectionTvAndroidRefreshPersonalizedRows=refreshPersonalizedRows;
    buildShell();

    // Ask APK v5 for private uploads, synced watchlist, personal signals & update check.
    if(androidBridgeV5){
      try{window.SelectionTvAndroid?.loadPrivateUploads?.(24)}catch{}
      try{window.SelectionTvAndroid?.loadWatchlist?.()}catch{}
      try{window.SelectionTvAndroid?.loadPersonalSignals?.()}catch{}
      try{window.SelectionTvAndroid?.checkAppUpdate?.()}catch{}
    }

    if(androidBridgeCompatible&&supportsLiveQuick())models.filter(m=>!m.isReserve).forEach(m=>queueQuick(m));

    const preparationStarted=Date.now();
    const readyPoll=setInterval(()=>{
      try{
        const raw=window.SelectionTvAndroid?.libraryStatus?.();
        const status=raw?JSON.parse(raw):null;
        if(status)libraryCount=Number(status.count)||0;
        if(status?.state==='ready'||window.SelectionTvAndroid?.isLibraryReady?.()===true){
          clearInterval(readyPoll);
          window.SelectionTvAndroidLibraryReady(libraryCount);
        }else if(status?.state==='error'||Date.now()-preparationStarted>=65000){
          clearInterval(readyPoll);libraryFailed=true;pumpQuick();pumpDeep();
        }
        scheduleStatus();
      }catch{}
    },1000);

    window.SelectionTvAndroidResume=()=>{
      for(const m of models)if(m.refreshAfterOpen){
        m.refreshAfterOpen=false;m.retryAfter=0;queueQuick(m,true);
      }
      if(current?.tile?.isConnected)focusTile(current);
    };

    setInterval(()=>{
      if(!libraryReady&&!libraryFailed)return;
      const busy=quickInflight>0||quickQueue.length>0||deepInflight>0||deepQueue.length>0||pendingLookups.size>0;
      if(!busy)return;
      pumpQuick();
      pumpDeep();
    },5000);
  });
})();
