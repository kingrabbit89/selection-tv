(()=>{
  if(window.parent===window)return;

  const PARENT=window.parent;
  const PARENT_ORIGIN=(()=>{
    try{
      const ancestor=location.ancestorOrigins?.[0]||'';
      if(ancestor&&ancestor!=='null')return ancestor;
      if(document.referrer){
        const ref=new URL(document.referrer);
        // latest.html redirects inside the GitHub Pages origin before the
        // weekly page loads. That same-origin referrer is NOT the Jellyfin
        // parent and must never be used as postMessage targetOrigin.
        if(/^https?:$/.test(ref.protocol)&&ref.origin!==location.origin&&ref.origin!=='null')return ref.origin;
      }
    }catch{}
    return '';
  })();
  const TARGET_ORIGIN=PARENT_ORIGIN||'*';
  const script=document.currentScript;
  const ROOT=new URL('../../',script?.src||location.href);
  const THEME_KEY='selectionTV_jf_theme_v1';
  const SAVED_STORE='selectionTV_saved_v1';
  const norm=s=>String(s||'').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g,'').replace(/[^a-z0-9]+/g,' ').trim();
  const clean=s=>String(s||'').replace(/\s+/g,' ').trim();
  const SELECTOR='article.week-card,article.feature,article.list-card,article.platform:not(.jellyfin-private-upload),article.release-card,article.expire-card,article.radar-card,article.torrent-card,table.schedule tbody tr';
  const observed=new WeakSet();
  const keyToNodes=new Map();
  const keyToResult=new Map();
  const titleToKey=new Map();
  const pendingVisible=new Map();
  const pendingRoots=new Set();
  let metadata={works:new Map(),links:new Map()};
  let personalSignals={wishes:new Set(),rated:new Map(),favoriteDirectors:new Set()};
  let activeFilter='all';
  let observer=null,sendTimer=null,parentReady=false,barMounted=false;

  const titleOf=el=>{
    if(el.matches('tr'))return clean(el.querySelector('.prog')?.childNodes?.[0]?.textContent||el.querySelector('.prog')?.textContent);
    return clean(el.dataset.title||el.querySelector('h3')?.textContent||'');
  };
  const yearOf=(el,title)=>{
    const w=metadata.works.get(norm(title));
    if(w?.year)return String(w.year);
    const text=el.querySelector('.work-meta,.meta2,.torrent-meta,.slot,.where,.service,.rel-date')?.textContent||el.textContent||'';
    return text.match(/\b(19|20)\d{2}\b/)?.[0]||'';
  };
  const imdbOf=title=>{
    const u=metadata.links.get(norm(title))?.imdb||'';
    return u.match(/\/title\/(tt\d+)/i)?.[1]||'';
  };
  const tmdbOf=title=>{
    const u=metadata.links.get(norm(title))?.tmdb||'';
    return u.match(/\/movie\/(\d+)/i)?.[1]||'';
  };
  const infoFor=el=>{
    const title=titleOf(el);if(!title)return null;
    const work=metadata.works.get(norm(title));
    const workId=el.dataset.workId||work?.id||'';
    const year=yearOf(el,title);
    const imdbId=imdbOf(title);
    const tmdbId=tmdbOf(title);
    const key=workId||imdbId||tmdbId||('title:'+norm(title)+'|'+year);
    return {key,title,year,imdbId,tmdbId,workId};
  };
  const parseDurationMinutes=str=>{
    const s=String(str||'');
    const hm=s.match(/(\d+)\s*h\s*(\d{1,2})?/i);
    if(hm)return Number(hm[1])*60+(Number(hm[2])||0);
    const m=s.match(/(\d{2,3})\s*min/i);
    if(m)return Number(m[1]);
    return 0;
  };
  const formatDuration=mins=>{
    if(!mins||mins<=0)return '';
    const h=Math.floor(mins/60),m=mins%60;
    return h>0?`${h} h ${String(m).padStart(2,'0')}`:`${m} min`;
  };
  const formatEndTime=mins=>{
    if(!mins||mins<=0)return '';
    const d=new Date(Date.now()+mins*60000);
    return `Finit à ${String(d.getHours()).padStart(2,'0')} h ${String(d.getMinutes()).padStart(2,'0')}`;
  };
  const bestScoreOf=el=>{
    let best=0;
    const title=titleOf(el);
    const w=metadata.works.get(norm(title));
    const texts=[
      ...[...el.querySelectorAll('.rating-pill')].map(x=>x.textContent||''),
      ...Object.values(w?.ratings||{}).map(String)
    ];
    for(const t of texts){
      const m10=t.match(/(\d+(?:[.,]\d+)?)\s*\/\s*10/);
      if(m10)best=Math.max(best,parseFloat(m10[1].replace(',','.')));
      const m5=t.match(/(\d+(?:[.,]\d+)?)\s*\/\s*5/);
      if(m5)best=Math.max(best,parseFloat(m5[1].replace(',','.'))*2);
      const mp=t.match(/(\d{2,3})\s*%/);
      if(mp)best=Math.max(best,parseFloat(mp[1])/10);
      const bare=t.match(/^(?:IMDb|SensCritique)?\s*(\d+(?:[.,]\d+)?)$/i);
      if(bare)best=Math.max(best,parseFloat(bare[1].replace(',','.')));
    }
    return best;
  };
  const durationOf=(el,item)=>{
    if(Number(item?.runTimeMinutes)>0)return Number(item.runTimeMinutes);
    const w=metadata.works.get(norm(titleOf(el)));
    return parseDurationMinutes(w?.duration||el.querySelector('.work-meta,.meta2')?.textContent||'');
  };
  const expiryDaysOf=el=>{
    if(!el.classList.contains('expire-card'))return null;
    const m=(el.textContent||'').match(/(\d{1,2})\s*(janvier|février|fevrier|mars|avril|mai|juin|juillet|août|aout|septembre|octobre|novembre|décembre|decembre)/i);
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
  const remember=(info,el)=>{
    let set=keyToNodes.get(info.key);if(!set){set=new Set();keyToNodes.set(info.key,set)}
    set.add(el);
    titleToKey.set(norm(info.title),info.key);
  };

  const applyThemePreference=()=>{
    let pref='cinema';
    try{pref=localStorage.getItem(THEME_KEY)||'cinema'}catch{}
    const dark=pref!=='paper';
    document.documentElement.classList.toggle('jellyfin-cinema-mode',dark);
    document.body.classList.toggle('jellyfin-cinema-mode',dark);
    const toggle=document.getElementById('jfThemeToggle');
    if(toggle)toggle.textContent=dark?'Mode papier':'Salle obscure';
  };

  const ensureStyle=()=>{
    if(document.getElementById('selectionTvJellyfinStyle'))return;
    const s=document.createElement('style');s.id='selectionTvJellyfinStyle';s.textContent=`
      .jellyfin-actions{display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-top:8px}
      .jellyfin-pill{display:inline-flex;align-items:center;gap:4px;min-height:24px;padding:3px 9px;border-radius:4px;border:1px solid #4f6f7e;background:#edf5f6;color:#173441;font:700 10.5px/1.2 Inter,Arial,sans-serif;letter-spacing:.02em;font-variant-numeric:tabular-nums}
      .jellyfin-pill.played{border-color:#47705b;background:#edf5ef;color:#214b35}
      .jellyfin-pill.quality{border-color:#8a7a54;background:#f6f1e5;color:#5c4b27}
      .jellyfin-pill.endtime{border-color:#b89c66;background:#faf4e6;color:#684f1e}
      .jellyfin-pill.sc-cue{border-color:#a57d34;background:#fbf2dc;color:#6b4b12}
      .jellyfin-pill.expiry-ok{border-color:#3f7c5a;background:#e6f6ec;color:#1b4d31}
      .jellyfin-pill.expiry-warn{border-color:#c96b2c;background:#fff0e4;color:#8a3c0c}
      .jellyfin-open,.jellyfin-play,.jellyfin-trailer{appearance:none;border-radius:5px;padding:5px 10px;font:700 11px/1.2 Inter,Arial,sans-serif;cursor:pointer;transition:background-color .14s ease,border-color .14s ease}
      .jellyfin-play{border:1px solid #2e7d52;background:#1f6541;color:#fff}
      .jellyfin-play:hover{background:#288053}
      .jellyfin-open{border:1px solid #39546a;background:#172f43;color:#fff}
      .jellyfin-open:hover{background:#24475f}
      .jellyfin-trailer{border:1px solid #8c7b65;background:transparent;color:inherit}
      .jellyfin-trailer:hover{border-color:#dfb871;color:#dfb871}
      .jf-filter-hidden{display:none!important}

      /* Cinema Command Bar */
      .jf-cinema-bar{
        position:sticky;top:0;z-index:120;
        display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:10px 14px;
        padding:11px 22px;
        background:#0b0e14;color:#f6f1e7;
        border-bottom:1px solid rgba(246,241,231,.14);
        box-shadow:0 6px 20px rgba(0,0,0,.45);
        font-family:Inter,Arial,sans-serif;
      }
      .jf-bar-group{display:flex;align-items:center;flex-wrap:wrap;gap:6px}
      .jf-bar-brand{font:700 15px/1 Georgia,serif;letter-spacing:.06em;text-transform:uppercase;color:#f6f1e7;margin-right:8px}
      .jf-bar-week{font:600 11px/1 Inter,Arial,sans-serif;color:#dfb871;margin-right:10px}
      .jf-chip{
        appearance:none;border:1px solid rgba(246,241,231,.14);border-radius:999px;
        background:rgba(255,255,255,.04);color:#d7d1c5;
        padding:6px 12px;font:600 12px/1.15 Inter,Arial,sans-serif;cursor:pointer;
        text-decoration:none;white-space:nowrap;font-variant-numeric:tabular-nums;
      }
      .jf-chip:hover{background:rgba(246,241,231,.11);color:#fff;border-color:rgba(246,241,231,.26)}
      .jf-chip.is-active{background:#dfb871;color:#12100c;border-color:#dfb871;font-weight:700}
      .jf-chip.gold{border-color:rgba(223,184,113,.45);background:rgba(223,184,113,.14);color:#f5dda8}
      .jf-chip.gold:hover{background:#dfb871;color:#12100c}
      .jf-chip:focus-visible{outline:2px solid #dfb871;outline-offset:2px}
      .jf-bar-count{margin-left:5px;opacity:.85;font-size:11px}

      /* Modals (Surprise & Trailer) */
      .jf-modal-backdrop{
        position:fixed;inset:0;z-index:300;background:rgba(6,8,12,.82);
        display:none;align-items:center;justify-content:center;padding:24px;
      }
      .jf-modal-backdrop.is-open{display:flex}
      .jf-modal{
        width:min(760px,100%);max-height:88vh;overflow:auto;
        background:#131822;color:#f6f1e7;border:1px solid rgba(246,241,231,.18);
        border-radius:12px;padding:24px 28px;box-shadow:0 24px 64px rgba(0,0,0,.68);
        font-family:Inter,Arial,sans-serif;
      }
      .jf-modal-grid{display:grid;grid-template-columns:160px minmax(0,1fr);gap:22px;align-items:start}
      .jf-modal-poster{width:160px;aspect-ratio:2/3;border-radius:7px;object-fit:cover;background:#1e2533;border:1px solid rgba(255,255,255,.12)}
      .jf-modal h3{margin:0 0 8px;font:700 24px/1.12 Georgia,serif;color:#f6f1e7}
      .jf-modal-kicker{font:700 11px/1.2 Inter,Arial,sans-serif;letter-spacing:.12em;text-transform:uppercase;color:#dfb871;margin-bottom:6px}
      .jf-modal-meta{font:500 13px/1.4 Inter,Arial,sans-serif;color:#c9c3b8;margin-bottom:10px}
      .jf-modal-desc{font:400 14.5px/1.55 Georgia,serif;color:#e8e2d7;margin:0 0 16px}
      .jf-modal-actions{display:flex;flex-wrap:wrap;gap:8px;align-items:center}

      /* Salle obscure (Cinema Dark Mode inside Jellyfin Web) */
      @media screen {
        html.jellyfin-cinema-mode,body.jellyfin-cinema-mode{
          background:#0d1016!important;color:#e5dfd4!important;
          -webkit-font-smoothing:antialiased;
        }
        body.jellyfin-cinema-mode>.toolbar{display:none!important}
        body.jellyfin-cinema-mode .book{
          display:flex;flex-direction:column;gap:22px;
          width:min(1340px,100%);margin:0 auto;padding:22px 20px 56px!important;
        }
        body.jellyfin-cinema-mode .page{
          width:100%!important;height:auto!important;min-height:0!important;
          margin:0!important;padding:28px 32px 24px!important;
          scroll-margin-top:68px;
          background:#131720!important;color:#e5dfd4!important;
          border:1px solid rgba(246,241,231,.09)!important;border-radius:12px!important;
          box-shadow:0 14px 36px rgba(0,0,0,.35)!important;
          overflow:visible!important;break-after:auto!important;
        }
        body.jellyfin-cinema-mode .jellyfin-private-uploads-page{
          order:-1;
          border-color:rgba(223,184,113,.28)!important;
          background:linear-gradient(180deg,#181c26 0%,#131720 100%)!important;
        }
        body.jellyfin-cinema-mode .jellyfin-private-upload>.program-actions{display:none!important}
        body.jellyfin-cinema-mode .visual{
          background:#0e121a!important;
          border:1px solid rgba(246,241,231,.08)!important;
          border-radius:8px!important;
          padding:8px!important;
        }
        body.jellyfin-cinema-mode .label,
        body.jellyfin-cinema-mode .subhead,
        body.jellyfin-cinema-mode article h4{
          color:#dfb871!important;font-size:10.5px!important;letter-spacing:.1em!important;
        }
        body.jellyfin-cinema-mode .meta{
          color:#c2bcb0!important;font-size:12px!important;line-height:1.4!important;
        }
        body.jellyfin-cinema-mode .slot{
          color:#f3ead9!important;font-weight:700!important;
        }
        body.jellyfin-cinema-mode .topbar{
          position:static!important;height:auto!important;margin:0 0 14px!important;padding:0 0 10px!important;
          border-bottom:1px solid rgba(246,241,231,.12)!important;
          color:#dfb871!important;font-size:11px!important;letter-spacing:.14em!important;
          display:flex;justify-content:space-between;align-items:baseline;
        }
        body.jellyfin-cinema-mode .topbar .issue{float:none!important;color:#989389!important;font-size:11.5px!important}
        body.jellyfin-cinema-mode .footer,body.jellyfin-cinema-mode .back-toc{
          position:static!important;margin-top:18px!important;padding-top:10px!important;
          border-top:1px solid rgba(246,241,231,.08)!important;color:#8e897f!important;font-size:11px!important;
        }
        body.jellyfin-cinema-mode .back-toc{display:inline-block;border-top:0!important;margin-top:10px!important;color:#dfb871!important}
        body.jellyfin-cinema-mode .kicker{font-size:11px!important;color:#dfb871!important;margin-top:0!important}
        body.jellyfin-cinema-mode .h1{font-size:clamp(24px,2.6vw,34px)!important;color:#f6f1e7!important;margin:6px 0 8px!important}
        body.jellyfin-cinema-mode .h2{font-size:clamp(20px,2vw,26px)!important;color:#f6f1e7!important;margin:6px 0 8px!important}
        body.jellyfin-cinema-mode .deck{font-size:14px!important;color:#b8b2a6!important;max-width:74ch!important;line-height:1.5!important}
        body.jellyfin-cinema-mode .rule{background:rgba(246,241,231,.10)!important;height:1px!important;margin:14px 0 18px!important}

        /* Flowing readable cinema grids */
        body.jellyfin-cinema-mode .feature-grid,
        body.jellyfin-cinema-mode .week-grid,
        body.jellyfin-cinema-mode .platform-grid,
        body.jellyfin-cinema-mode .release-grid,
        body.jellyfin-cinema-mode .expire-grid,
        body.jellyfin-cinema-mode .radar-grid,
        body.jellyfin-cinema-mode .torrent-grid,
        body.jellyfin-cinema-mode .list-grid{
          display:grid!important;
          grid-template-columns:repeat(auto-fill,minmax(340px,1fr))!important;
          gap:18px!important;height:auto!important;
        }
        body.jellyfin-cinema-mode article.feature,
        body.jellyfin-cinema-mode article.week-card,
        body.jellyfin-cinema-mode article.platform,
        body.jellyfin-cinema-mode article.release-card,
        body.jellyfin-cinema-mode article.expire-card,
        body.jellyfin-cinema-mode article.radar-card,
        body.jellyfin-cinema-mode article.torrent-card,
        body.jellyfin-cinema-mode article.list-card{
          background:#181d28!important;
          border:1px solid rgba(246,241,231,.09)!important;
          border-radius:10px!important;padding:16px!important;
          height:auto!important;min-height:0!important;
          transition:border-color .15s ease,background-color .15s ease;
        }
        body.jellyfin-cinema-mode article.jf-in-library{
          border-color:rgba(70,188,128,.34)!important;
          box-shadow:inset 3px 0 0 #46bc80;
        }
        body.jellyfin-cinema-mode article.jf-is-played{opacity:.68}
        body.jellyfin-cinema-mode article.jf-is-played:hover{opacity:1}
        body.jellyfin-cinema-mode article h3{
          font-size:18px!important;line-height:1.18!important;color:#f6f1e7!important;margin:4px 0 6px!important;
        }
        body.jellyfin-cinema-mode article p,
        body.jellyfin-cinema-mode .reason,
        body.jellyfin-cinema-mode .why2,
        body.jellyfin-cinema-mode .interest,
        body.jellyfin-cinema-mode .why-release{
          font-size:13.5px!important;line-height:1.5!important;color:#d6d0c4!important;
        }
        body.jellyfin-cinema-mode .work-meta,
        body.jellyfin-cinema-mode .meta2,
        body.jellyfin-cinema-mode .torrent-meta,
        body.jellyfin-cinema-mode .slot,
        body.jellyfin-cinema-mode .where,
        body.jellyfin-cinema-mode .service,
        body.jellyfin-cinema-mode .rel-date,
        body.jellyfin-cinema-mode .deadline{
          font-size:12px!important;line-height:1.4!important;color:#a9a397!important;
        }
        body.jellyfin-cinema-mode .visual img,
        body.jellyfin-cinema-mode .platform-poster,
        body.jellyfin-cinema-mode article>img{
          border-radius:6px!important;
          border:1px solid rgba(255,255,255,.10)!important;
          background:#0e121a!important;
          max-height:220px!important;
        }
        body.jellyfin-cinema-mode .program-actions button.jellyfin-trailer{
          background:rgba(223,184,113,.10)!important;
          border:1px solid rgba(223,184,113,.42)!important;
          color:#f4dca6!important;
          font-size:11.5px!important;padding:5px 9px!important;border-radius:5px!important;
        }
        body.jellyfin-cinema-mode .program-actions button.jellyfin-trailer:hover{
          background:rgba(223,184,113,.22)!important;color:#fff!important;
        }
        body.jellyfin-cinema-mode .rating-pill{
          background:rgba(255,255,255,.06)!important;border:1px solid rgba(246,241,231,.14)!important;
          color:#f3ead9!important;font-size:11.5px!important;padding:3px 8px!important;border-radius:4px!important;
          text-decoration:none!important;
        }
        body.jellyfin-cinema-mode .rating-date{color:#8f8a80!important;font-size:11px!important}
        body.jellyfin-cinema-mode .program-actions a,
        body.jellyfin-cinema-mode .program-actions button.save,
        body.jellyfin-cinema-mode .program-actions button.seen-btn{
          background:rgba(255,255,255,.05)!important;border:1px solid rgba(246,241,231,.15)!important;
          color:#dfd9ce!important;font-size:11.5px!important;padding:5px 9px!important;border-radius:5px!important;
        }
        body.jellyfin-cinema-mode .program-actions a:hover,
        body.jellyfin-cinema-mode .program-actions button.save:hover,
        body.jellyfin-cinema-mode .program-actions button.seen-btn:hover{
          border-color:#dfb871!important;color:#f6f1e7!important;
        }
        body.jellyfin-cinema-mode .program-actions button.save.saved{
          background:rgba(223,184,113,.18)!important;border-color:#dfb871!important;color:#f7dfaa!important;
        }
        body.jellyfin-cinema-mode .program-actions button.seen-btn.seen-on{
          background:rgba(70,188,128,.16)!important;border-color:#46bc80!important;color:#b8f3d2!important;
        }
        body.jellyfin-cinema-mode .jellyfin-pill{
          background:rgba(21,58,40,.9)!important;border-color:rgba(70,188,128,.5)!important;color:#dcfce7!important;
        }
        body.jellyfin-cinema-mode .jellyfin-pill.played{
          background:rgba(255,255,255,.07)!important;border-color:rgba(246,241,231,.2)!important;color:#cbd5e1!important;
        }
        body.jellyfin-cinema-mode .jellyfin-pill.quality{
          background:rgba(223,184,113,.15)!important;border-color:rgba(223,184,113,.45)!important;color:#f7dfaa!important;
        }
        body.jellyfin-cinema-mode .jellyfin-pill.endtime{
          background:rgba(223,184,113,.10)!important;border-color:rgba(223,184,113,.32)!important;color:#ead29d!important;
        }
        body.jellyfin-cinema-mode .jellyfin-pill.sc-cue{
          background:rgba(223,184,113,.18)!important;border-color:rgba(223,184,113,.55)!important;color:#fae5b4!important;
        }
        body.jellyfin-cinema-mode .jellyfin-pill.expiry-ok{
          background:rgba(21,58,40,.85)!important;border-color:rgba(70,188,128,.5)!important;color:#d6fae4!important;
        }
        body.jellyfin-cinema-mode .jellyfin-pill.expiry-warn{
          background:rgba(82,42,14,.9)!important;border-color:rgba(231,147,79,.65)!important;color:#ffebd9!important;
        }
        body.jellyfin-cinema-mode .jellyfin-open{
          background:rgba(255,255,255,.09)!important;border-color:rgba(246,241,231,.24)!important;color:#f6f1e7!important;
        }
        body.jellyfin-cinema-mode .jellyfin-open:hover{background:rgba(255,255,255,.16)!important}
        body.jellyfin-cinema-mode .jellyfin-play{
          background:#24734a!important;border-color:#46bc80!important;color:#fff!important;
        }
        body.jellyfin-cinema-mode .jellyfin-play:hover{background:#2d8d5b!important}

        /* Tables & TOC in dark mode */
        body.jellyfin-cinema-mode .schedule,body.jellyfin-cinema-mode .radar-table{
          width:100%!important;border-collapse:collapse!important;font-size:13px!important;
        }
        body.jellyfin-cinema-mode .schedule th,body.jellyfin-cinema-mode .radar-table th{
          color:#dfb871!important;border-bottom:1px solid rgba(246,241,231,.16)!important;padding:10px 8px!important;font-size:11px!important;
        }
        body.jellyfin-cinema-mode .schedule td,body.jellyfin-cinema-mode .radar-table td{
          color:#dfd9ce!important;border-bottom:1px solid rgba(246,241,231,.08)!important;padding:12px 8px!important;font-size:13px!important;
        }
        body.jellyfin-cinema-mode .schedule .prog{color:#f6f1e7!important;font-size:15px!important}
        body.jellyfin-cinema-mode .toc-link{
          color:#e8e2d7!important;border-bottom:1px solid rgba(246,241,231,.08)!important;padding:8px 0!important;font-size:13.5px!important;
        }
        body.jellyfin-cinema-mode .toc-sub{color:#9a958b!important;font-size:11.5px!important}
        body.jellyfin-cinema-mode .toc-page{color:#dfb871!important}
        body.jellyfin-cinema-mode .jellyfin-private-note,
        body.jellyfin-cinema-mode .note,
        body.jellyfin-cinema-mode .selection-principle{
          background:rgba(223,184,113,.08)!important;border-left:3px solid #dfb871!important;
          color:#dfd9ce!important;font-size:13px!important;padding:10px 14px!important;border-radius:0 6px 6px 0!important;
        }
        body.jellyfin-cinema-mode .cover-strip{height:auto!important;min-height:260px!important}
        body.jellyfin-cinema-mode .private-retry{
          background:#dfb871;color:#12100c;border:0;border-radius:6px;padding:8px 14px;font:700 12px Inter,Arial,sans-serif;cursor:pointer;margin-top:10px;
        }
      }
      @media print{
        .jf-cinema-bar,.jf-modal-backdrop,.jellyfin-actions{display:none!important}
      }
    `;document.head.append(s);
    applyThemePreference();
  };

  const openModal=(html,onBind)=>{
    let backdrop=document.getElementById('jfCinemaModal');
    if(!backdrop){
      backdrop=document.createElement('div');backdrop.id='jfCinemaModal';backdrop.className='jf-modal-backdrop';
      backdrop.onclick=e=>{if(e.target===backdrop)closeModal()};
      document.body.append(backdrop);
      document.addEventListener('keydown',e=>{if(e.key==='Escape'&&backdrop.classList.contains('is-open'))closeModal()});
    }
    backdrop.innerHTML=`<div class="jf-modal" role="dialog" aria-modal="true">${html}</div>`;
    backdrop.classList.add('is-open');
    if(typeof onBind==='function')onBind(backdrop);
  };
  const closeModal=()=>{
    document.getElementById('jfCinemaModal')?.classList.remove('is-open');
  };

  const openTrailerModal=(title,year,el)=>{
    const q=encodeURIComponent(`${title} ${year||''} bande annonce trailer`.trim());
    const ytUrl='https://www.youtube.com/results?search_query='+q;
    const links=metadata.links.get(norm(title))||{};
    const img=el?.querySelector('img')?.currentSrc||metadata.works.get(norm(title))?.image||'';
    openModal(`
      <div class="jf-modal-grid">
        ${img?`<img class="jf-modal-poster" src="${img}" referrerpolicy="no-referrer" alt="">`:'<div class="jf-modal-poster"></div>'}
        <div>
          <div class="jf-modal-kicker">Bande-annonce</div>
          <h3>${clean(title)}</h3>
          <div class="jf-modal-meta">${year?year+' · ':''}Ouverture directe de la bande-annonce</div>
          <div class="jf-modal-actions">
            <a class="jf-chip is-active" href="${ytUrl}" target="_blank" rel="noopener">▶ Rechercher sur YouTube</a>
            ${links.allocine?`<a class="jf-chip" href="${links.allocine}" target="_blank" rel="noopener">AlloCiné</a>`:''}
            ${links.imdb?`<a class="jf-chip" href="${links.imdb}" target="_blank" rel="noopener">IMDb</a>`:''}
            ${links.sc?`<a class="jf-chip" href="${links.sc}" target="_blank" rel="noopener">SensCritique</a>`:''}
            <button type="button" class="jf-chip" id="jfModalClose">Fermer</button>
          </div>
        </div>
      </div>
    `,b=>{b.querySelector('#jfModalClose').onclick=closeModal});
  };

  const openSurpriseModal=()=>{
    const ready=[];
    for(const [key,res] of keyToResult.entries()){
      if(!res.found||res.played)continue;
      const el=[...(keyToNodes.get(key)||[])].find(n=>n.isConnected&&!n.matches('tr'));
      if(!el)continue;
      ready.push({key,res,el,score:bestScoreOf(el)});
    }
    const pool=ready.filter(x=>x.score>=7.2);
    const list=pool.length?pool:ready;
    if(!list.length){
      openModal(`
        <div class="jf-modal-kicker">Surprends-moi</div>
        <h3>Aucun film prêt détecté pour l’instant</h3>
        <p class="jf-modal-desc">Faites défiler quelques secondes ou attendez la fin de la synchronisation Jellyfin, puis relancez le tirage.</p>
        <div class="jf-modal-actions"><button type="button" class="jf-chip is-active" id="jfModalClose">Fermer</button></div>
      `,b=>{b.querySelector('#jfModalClose').onclick=closeModal});
      return;
    }
    const pick=list[Math.floor(Math.random()*list.length)];
    const title=titleOf(pick.el);
    const w=metadata.works.get(norm(title))||{};
    const mins=durationOf(pick.el,pick.res);
    const img=pick.el.querySelector('img')?.currentSrc||w.image||'';
    const desc=[...pick.el.querySelectorAll('p,.reason,.why2,.interest')].map(x=>clean(x.textContent)).filter(t=>t.length>20).slice(0,2).join(' ');
    openModal(`
      <div class="jf-modal-grid">
        ${img?`<img class="jf-modal-poster" src="${img}" referrerpolicy="no-referrer" alt="">`:'<div class="jf-modal-poster"></div>'}
        <div>
          <div class="jf-modal-kicker">Suggestion du soir · Prêt sur votre Jellyfin</div>
          <h3>${clean(title)}</h3>
          <div class="jf-modal-meta">${[w.director||w.creator,w.year,mins?formatDuration(mins):'',mins?formatEndTime(mins):'',pick.res.quality].filter(Boolean).join(' · ')}</div>
          <p class="jf-modal-desc">${desc||'Un titre retenu cette semaine dans la Sélection TV et déjà disponible dans votre médiathèque.'}</p>
          <div class="jf-modal-actions">
            <button type="button" class="jellyfin-play" id="jfSurpPlay">▶ Lancer maintenant</button>
            <button type="button" class="jellyfin-open" id="jfSurpOpen">Ouvrir dans Jellyfin</button>
            <button type="button" class="jf-chip gold" id="jfSurpAgain">Autre tirage</button>
            <button type="button" class="jf-chip" id="jfModalClose">Fermer</button>
          </div>
        </div>
      </div>
    `,b=>{
      b.querySelector('#jfSurpPlay').onclick=()=>{closeModal();PARENT.postMessage({type:'selection-tv:jellyfin-play',itemId:pick.res.itemId,request:infoFor(pick.el)},TARGET_ORIGIN)};
      b.querySelector('#jfSurpOpen').onclick=()=>{closeModal();PARENT.postMessage({type:'selection-tv:jellyfin-open',itemId:pick.res.itemId,request:infoFor(pick.el)},TARGET_ORIGIN)};
      b.querySelector('#jfSurpAgain').onclick=openSurpriseModal;
      b.querySelector('#jfModalClose').onclick=closeModal;
    });
  };

  const applyFilter=()=>{
    const nodes=[...document.querySelectorAll(SELECTOR)];
    for(const el of nodes){
      const info=infoFor(el);
      const res=info?keyToResult.get(info.key):null;
      let keep=true;
      if(activeFilter==='ready')keep=!!(res&&res.found&&!res.played);
      else if(activeFilter==='missing')keep=!(res&&res.found);
      else if(activeFilter==='short'){const m=durationOf(el,res);keep=m>0&&m<=105}
      else if(activeFilter==='high')keep=bestScoreOf(el)>=7.5;
      el.classList.toggle('jf-filter-hidden',!keep);
    }
    const readyBtn=document.querySelector('[data-jf-filter="ready"]');
    if(readyBtn){
      const readyCount=[...keyToResult.values()].filter(r=>r.found&&!r.played).length;
      readyBtn.innerHTML='▶ Prêts à lancer'+(readyCount?`<span class="jf-bar-count">${readyCount}</span>`:'');
    }
  };

  const mountCinemaBar=()=>{
    if(barMounted||!document.querySelector('.book'))return;
    barMounted=true;
    const week=window.SELECTION_TV_WEEK_DATA||{};
    const bar=document.createElement('div');bar.className='jf-cinema-bar';
    const day=todayFrenchDay();
    bar.innerHTML=`
      <div class="jf-bar-group">
        <span class="jf-bar-brand">Sélection TV</span>
        <span class="jf-bar-week">${clean(week.short||week.week||'')}</span>
        <button type="button" class="jf-chip" data-jf-jump="#${day}-selection">Ce soir</button>
        <button type="button" class="jf-chip gold" data-jf-jump="#jellyfin-uploads-1">Vos Uploads</button>
        <button type="button" class="jf-chip" data-jf-jump="#rendezvous-1">Rendez-vous</button>
        <button type="button" class="jf-chip" data-jf-jump="#avant-disparition">Expire bientôt</button>
        <button type="button" class="jf-chip" data-jf-jump="#sommaire">Sommaire</button>
      </div>
      <div class="jf-bar-group">
        <button type="button" class="jf-chip is-active" data-jf-filter="all">Tout</button>
        <button type="button" class="jf-chip" data-jf-filter="ready">▶ Prêts à lancer</button>
        <button type="button" class="jf-chip" data-jf-filter="missing">Manquants</button>
        <button type="button" class="jf-chip" data-jf-filter="short">&lt; 1 h 45</button>
        <button type="button" class="jf-chip" data-jf-filter="high">Notes ≥ 7,5</button>
        <button type="button" class="jf-chip gold" id="jfSurpriseBtn">Surprends-moi</button>
        <button type="button" class="jf-chip" id="jfThemeToggle">Mode papier</button>
      </div>
    `;
    bar.querySelectorAll('[data-jf-jump]').forEach(btn=>{
      btn.onclick=()=>{
        const target=document.querySelector(btn.dataset.jfJump);
        if(target)target.scrollIntoView({behavior:'smooth',block:'start'});
      };
    });
    bar.querySelectorAll('[data-jf-filter]').forEach(btn=>{
      btn.onclick=()=>{
        activeFilter=btn.dataset.jfFilter;
        bar.querySelectorAll('[data-jf-filter]').forEach(x=>x.classList.toggle('is-active',x===btn));
        // When filtering by library status, ask Jellyfin for any unqueried cards too.
        if(activeFilter==='ready'||activeFilter==='missing')scan(document,true);
        applyFilter();
      };
    });
    bar.querySelector('#jfSurpriseBtn').onclick=openSurpriseModal;
    bar.querySelector('#jfThemeToggle').onclick=()=>{
      const next=document.body.classList.contains('jellyfin-cinema-mode')?'paper':'cinema';
      try{localStorage.setItem(THEME_KEY,next)}catch{}
      applyThemePreference();
    };
    document.body.prepend(bar);
    applyThemePreference();
  };

  const applyPersonalCues=el=>{
    if(!el||el.matches('tr'))return;
    const title=titleOf(el);if(!title)return;
    const k=norm(title);
    const w=metadata.works.get(k)||{};
    let cueText='';
    if(personalSignals.wishes.has(k))cueText='★ Envie SensCritique';
    else if(personalSignals.rated.has(k)){
      const r=personalSignals.rated.get(k);
      cueText=`★ SC ${r.rating}/10`+(r.heart?' ♥':'');
    }else{
      const dir=(w.director||w.creator||'').split(/[,/]/).map(norm).find(d=>d&&personalSignals.favoriteDirectors.has(d));
      if(dir)cueText='★ Cinéaste suivi';
    }
    const existing=el.querySelector('.jellyfin-pill.sc-cue');
    if(!cueText){existing?.remove();return}
    if(existing){existing.textContent=cueText;return}
    const anchor=el.querySelector('.ratings')||el.querySelector('.work-meta');
    if(anchor){
      const span=document.createElement('span');span.className='jellyfin-pill sc-cue';span.textContent=cueText;
      anchor.append(' ',span);
    }
  };

  const decorateBaseCard=el=>{
    if(!el||el.dataset.jfDecorated==='1')return;
    el.dataset.jfDecorated='1';
    if(!el.matches('tr')){
      const mins=durationOf(el,null);
      if(mins>0){
        const meta=el.querySelector('.work-meta,.meta2');
        if(meta&&!meta.querySelector('.jellyfin-endtime')){
          const span=document.createElement('span');span.className='jellyfin-pill endtime jellyfin-endtime';
          span.dataset.minutes=String(mins);span.textContent=formatEndTime(mins);
          meta.append(' ',span);
        }
      }
      const actions=el.querySelector('.program-actions');
      if(actions&&!actions.querySelector('.jellyfin-trailer')){
        const tBtn=document.createElement('button');tBtn.type='button';tBtn.className='jellyfin-trailer';
        tBtn.textContent='Bande-annonce';
        tBtn.onclick=()=>openTrailerModal(titleOf(el),yearOf(el,titleOf(el)),el);
        actions.append(tBtn);
      }
      const expDays=expiryDaysOf(el);
      if(expDays!=null&&!el.querySelector('.jellyfin-expiry-pill')){
        const p=document.createElement('span');p.className='jellyfin-pill expiry-warn jellyfin-expiry-pill';
        p.textContent=expDays===0?'Expire aujourd’hui · absent':`Expire J-${expDays} · absent`;
        (el.querySelector('.deadline')||el.querySelector('.work-meta')||el).append(' ',p);
      }
      applyPersonalCues(el);
    }
  };

  const render=(item)=>{
    keyToResult.set(item.key,item);
    const nodes=keyToNodes.get(item.key);if(!nodes)return;
    for(const el of nodes){
      el.classList.toggle('jf-in-library',!!item.found);
      el.classList.toggle('jf-is-played',!!(item.found&&item.played));

      const exp=el.querySelector('.jellyfin-expiry-pill');
      if(exp){
        if(item.found){exp.className='jellyfin-pill expiry-ok jellyfin-expiry-pill';exp.textContent='✓ Déjà sécurisé dans Jellyfin'}
        else{
          const d=expiryDaysOf(el);
          exp.className='jellyfin-pill expiry-warn jellyfin-expiry-pill';
          exp.textContent=d===0?'Expire aujourd’hui · absent':`Expire J-${d} · absent`;
        }
      }

      let box=el.querySelector('.jellyfin-actions');
      if(!item.found){box?.remove();continue}
      if(!box){box=document.createElement('div');box.className='jellyfin-actions';const actions=el.querySelector('.program-actions');(actions||el).append(box)}
      box.textContent='';
      const present=document.createElement('span');present.className='jellyfin-pill';present.textContent='Dans Jellyfin';box.append(present);
      if(item.played){const seen=document.createElement('span');seen.className='jellyfin-pill played';seen.textContent='✓ Vu dans Jellyfin';box.append(seen)}
      if(item.quality){const q=document.createElement('span');q.className='jellyfin-pill quality';q.textContent=item.quality;box.append(q)}
      if(Number(item.playbackPositionMinutes)>0){
        const rp=document.createElement('span');rp.className='jellyfin-pill endtime';
        rp.textContent=`Reprise ${formatDuration(Number(item.playbackPositionMinutes))}`;box.append(rp);
      }
      const play=document.createElement('button');play.type='button';play.className='jellyfin-play';
      play.textContent=Number(item.playbackPositionMinutes)>0?'▶ Reprendre':'▶ Lancer';
      play.onclick=()=>PARENT.postMessage({
        type:'selection-tv:jellyfin-play',
        itemId:item.itemId,
        resume:Number(item.playbackPositionMinutes)>0,
        request:infoFor(el)
      },TARGET_ORIGIN);
      box.append(play);
      const open=document.createElement('button');open.type='button';open.className='jellyfin-open';open.textContent='Ouvrir dans Jellyfin';
      open.onclick=()=>PARENT.postMessage({
        type:'selection-tv:jellyfin-open',
        itemId:item.itemId,
        request:infoFor(el)
      },TARGET_ORIGIN);
      box.append(open);
    }
    if(activeFilter!=='all')applyFilter();
    else{
      const readyBtn=document.querySelector('[data-jf-filter="ready"]');
      if(readyBtn){
        const readyCount=[...keyToResult.values()].filter(r=>r.found&&!r.played).length;
        readyBtn.innerHTML='▶ Prêts à lancer'+(readyCount?`<span class="jf-bar-count">${readyCount}</span>`:'');
      }
    }
  };
  const request=items=>{
    if(!parentReady||!items.length)return false;
    PARENT.postMessage({type:'selection-tv:jellyfin-query',version:1,items},TARGET_ORIGIN);
    return true;
  };
  const observeElement=(el,immediate=false)=>{
    decorateBaseCard(el);
    if(observed.has(el)){
      if(immediate){const info=infoFor(el);if(info&&!keyToResult.has(info.key))request([info])}
      return;
    }
    observed.add(el);
    const info=infoFor(el);if(!info)return;remember(info,el);
    if(keyToResult.has(info.key)){render(keyToResult.get(info.key));return}
    if(immediate||!observer)request([info]);else observer.observe(el);
  };
  const scan=(root,immediate=false)=>{
    if(root?.matches?.(SELECTOR))observeElement(root,immediate);
    root?.querySelectorAll?.(SELECTOR).forEach(el=>observeElement(el,immediate));
  };
  const initObserver=()=>{
    if('IntersectionObserver'in window){
      observer=new IntersectionObserver(entries=>{
        const batch=[];
        for(const e of entries){
          if(!e.isIntersecting)continue;
          const info=infoFor(e.target);if(!info)continue;
          remember(info,e.target);
          if(!parentReady){pendingVisible.set(info.key,info);continue}
          observer.unobserve(e.target);batch.push(info);
        }
        request(batch);
      },{rootMargin:'350px 0px'});
    }
    scan(document);
    new MutationObserver(records=>{
      for(const r of records)for(const n of r.addedNodes)if(n instanceof Element)pendingRoots.add(n);
      clearTimeout(sendTimer);
      sendTimer=setTimeout(()=>{const roots=[...pendingRoots];pendingRoots.clear();for(const root of roots)if(root.isConnected)scan(root)},80);
    }).observe(document.body,{childList:true,subtree:true});
  };

  // Sync "Vu" clicks back to Jellyfin & "À récupérer" clicks to server watchlist
  document.addEventListener('selectiontv:seenchange',e=>{
    const title=e?.detail?.title;if(!title||!parentReady)return;
    const key=titleToKey.get(norm(title));
    const res=key?keyToResult.get(key):null;
    if(!res?.found||!res.itemId)return;
    let isNowSeen=false;
    try{
      const seenStore=JSON.parse(localStorage.getItem('selectionTV_seen_v2')||'{}');
      const savedStore=JSON.parse(localStorage.getItem(SAVED_STORE)||'{}');
      isNowSeen=!!(seenStore['title:'+norm(title)]||Object.values(seenStore).some(x=>norm(x?.title)===norm(title))||savedStore[norm(title)]?.status==='vu');
    }catch{}
    PARENT.postMessage({type:'selection-tv:jellyfin-mark-played',itemId:res.itemId,played:isNowSeen},TARGET_ORIGIN);
  });

  document.addEventListener('click',e=>{
    const saveBtn=e.target?.closest?.('button.save');
    if(!saveBtn||!parentReady)return;
    const card=saveBtn.closest('article,tr');
    const title=card?titleOf(card):'';
    if(!title)return;
    setTimeout(()=>{
      try{
        const all=JSON.parse(localStorage.getItem(SAVED_STORE)||'{}');
        const entry=all[norm(title)];
        const saved=!!(entry&&(entry.status||'a-recuperer')==='a-recuperer');
        PARENT.postMessage({
          type:'selection-tv:watchlist-toggle',
          action:saved?'add':'remove',
          item:{
            key:norm(title),title,year:yearOf(card,title),imdbId:imdbOf(title),
            context:entry?.context||'Sélection TV',badge:entry?.badge||'',url:entry?.url||location.href
          }
        },TARGET_ORIGIN);
      }catch{}
    },40);
  });

  const refreshVisible=()=>{
    if(document.visibilityState==='hidden'||!parentReady)return;
    const items=new Map();
    for(const el of document.querySelectorAll(SELECTOR)){
      const info=infoFor(el);if(!info)continue;
      const rect=el.getBoundingClientRect();
      const inView=rect.width&&rect.height&&rect.bottom>=0&&rect.top<=innerHeight;
      if(!inView&&!keyToResult.get(info.key)?.found)continue;
      remember(info,el);items.set(info.key,info);
    }
    request([...items.values()]);
    document.querySelectorAll('.jellyfin-endtime[data-minutes]').forEach(el=>{
      el.textContent=formatEndTime(Number(el.dataset.minutes));
    });
  };
  window.addEventListener('focus',refreshVisible);
  document.addEventListener('visibilitychange',refreshVisible);
  setInterval(refreshVisible,60000);

  Promise.all([
    fetch(new URL('data/works.json',ROOT),{cache:'no-store'}).then(r=>r.ok?r.json():{works:[]}).catch(()=>({works:[]})),
    fetch(new URL('data/links.json',ROOT),{cache:'no-store'}).then(r=>r.ok?r.json():{links:{}}).catch(()=>({links:{}}))
  ]).then(([wd,ld])=>{
    metadata.works=new Map((wd.works||[]).filter(w=>w?.title).map(w=>[norm(w.title),w]));
    metadata.links=new Map(Object.entries(ld.links||{}).map(([k,v])=>[norm(k),v]));
    ensureStyle();mountCinemaBar();initObserver();
    if(parentReady)scan(document);
  });

  window.addEventListener('message',e=>{
    if(e.source!==PARENT||(PARENT_ORIGIN&&e.origin!==PARENT_ORIGIN)||!e.data)return;
    if(e.data.type==='selection-tv:jellyfin-ready'){
      parentReady=true;
      ensureStyle();mountCinemaBar();
      if(pendingVisible.size){request([...pendingVisible.values()]);pendingVisible.clear()}
      scan(document);
      PARENT.postMessage({type:'selection-tv:watchlist-load',version:1},TARGET_ORIGIN);
      PARENT.postMessage({type:'selection-tv:personal-signals-load',version:1},TARGET_ORIGIN);
    }
    if(e.data.type==='selection-tv:jellyfin-result'&&Array.isArray(e.data.items))e.data.items.forEach(render);
    if(e.data.type==='selection-tv:watchlist-data'&&Array.isArray(e.data.items)){
      try{
        const all=JSON.parse(localStorage.getItem(SAVED_STORE)||'{}');
        let changed=false;
        for(const item of e.data.items){
          const k=norm(item.title||item.key||'');if(!k)continue;
          if(!all[k]){
            all[k]={title:item.title,context:item.context||'Synchronisé depuis TV',badge:item.badge||'SÉLECTION TV',url:item.url||location.href,added:item.addedAt||new Date().toISOString(),status:'a-recuperer'};
            changed=true;
          }
        }
        if(changed){
          localStorage.setItem(SAVED_STORE,JSON.stringify(all));
          const cnt=document.getElementById('savedCount');
          if(cnt)cnt.textContent=String(Object.values(all).filter(x=>(x.status||'a-recuperer')==='a-recuperer').length);
        }
      }catch{}
    }
    if(e.data.type==='selection-tv:personal-signals-data'&&e.data.signals){
      const sig=e.data.signals;
      personalSignals.wishes=new Set((sig.wishes||[]).map(norm));
      personalSignals.favoriteDirectors=new Set((sig.favoriteDirectors||[]).map(norm));
      personalSignals.rated=new Map();
      for(const r of sig.rated||[])if(r?.title)personalSignals.rated.set(norm(r.title),r);
      document.querySelectorAll(SELECTOR).forEach(applyPersonalCues);
    }
  });
})();

/* ---- Jellyfin-only private forum uploads ---- */
(()=>{
  if(window.parent===window)return;
  const PARENT=window.parent;
  const PARENT_ORIGIN=(()=>{
    try{
      const ancestor=location.ancestorOrigins?.[0]||'';
      if(ancestor&&ancestor!=='null')return ancestor;
      if(document.referrer){
        const ref=new URL(document.referrer);
        // latest.html redirects inside the GitHub Pages origin before the
        // weekly page loads. That same-origin referrer is NOT the Jellyfin
        // parent and must never be used as postMessage targetOrigin.
        if(/^https?:$/.test(ref.protocol)&&ref.origin!==location.origin&&ref.origin!=='null')return ref.origin;
      }
    }catch{}
    return '';
  })();
  const TARGET_ORIGIN=PARENT_ORIGIN||'*';
  const norm=s=>String(s||'').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g,'').replace(/[^a-z0-9]+/g,' ').trim();
  const esc=s=>String(s??'').replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
  const fmtDate=value=>{
    if(!value)return '';
    const d=new Date(value);if(Number.isNaN(d.getTime()))return '';
    try{return new Intl.DateTimeFormat('fr-FR',{day:'2-digit',month:'2-digit',hour:'2-digit',minute:'2-digit'}).format(d)}
    catch{return ''}
  };
  const safeUrl=u=>{
    if(u==null)return '';
    const raw=String(u).trim();
    if(!raw||/^(?:undefined|null)$/i.test(raw))return '';
    try{const x=new URL(raw,location.href);return /^https?:$/.test(x.protocol)?x.href:''}catch{return ''}
  };
  const makeLink=(label,url,cls='')=>{
    const u=safeUrl(url);if(!u)return null;
    const a=document.createElement('a');a.href=u;a.target='_blank';a.rel='noopener';a.textContent=label;if(cls)a.className=cls;return a;
  };
  const catalogPromise=Promise.all([
    fetch(new URL('../../data/links.json?v=20260925-private',document.currentScript?.src||location.href),{cache:'no-store'}).then(r=>r.ok?r.json():{links:{}}),
    fetch(new URL('../../data/works.json?v=20260925-private',document.currentScript?.src||location.href),{cache:'no-store'})
      .then(r=>r.ok?r.json().then(d=>({...d,base:new URL('../',r.url||new URL('data/works.json',ROOT))})):{works:[]})
  ]).then(([ld,wd])=>({
    links:new Map(Object.entries(ld.links||{}).map(([k,v])=>[norm(k),v])),
    // A poster copied into the site (assets/posters/…) is relative to its root.
    works:new Map((wd.works||[]).map(w=>[norm(w.title),w.image&&wd.base&&!/^(?:[a-z][a-z0-9+.-]*:|\/\/)/i.test(w.image)?{...w,image:new URL(w.image,wd.base).href}:w]))
  })).catch(()=>({links:new Map(),works:new Map()}));

  // Older Plugin Pages shells can load this bridge without the new issue
  // loader. Bootstrap the shared formatter here too; missing optional ratings
  // must never prevent the private cards themselves from being displayed.
  const formatterReady=window.SelectionTVRatingFormat?Promise.resolve():
    (window.SelectionTVRatingFormatReady||=new Promise(resolve=>{
      const script=document.createElement('script');
      const current=document.currentScript?.src||location.href;
      script.src=new URL('rating-format.js'+new URL(current).search,current).href;
      script.onload=script.onerror=resolve;document.head.append(script);
      setTimeout(resolve,4000);
    }));

  // Bound optional catalogue waiting once for this frame, rather than once
  // per progress payload. A progress update carries the complete snapshot;
  // if updates were superseded while dependencies loaded, patch all entries.
  let privateDataSettled=false;
  const privateDataReady=Promise.all([
    Promise.race([catalogPromise,new Promise(resolve=>setTimeout(()=>resolve({links:new Map(),works:new Map()}),4000))]),
    formatterReady
  ]).then(([catalog])=>{privateDataSettled=true;return catalog});

  const ratingBox=(ratings,links)=>{
    if(!window.SelectionTVRatingFormat?.entries(ratings).length)return null;
    const box=document.createElement('div');box.className='ratings';
    window.SelectionTVRatingFormat.appendTo(box,ratings,links);
    if(box.children.length){
      const d=document.createElement('span');d.className='rating-date';d.textContent='relevé automatiquement';box.append(d);
      return box;
    }
    return null;
  };

  const hydrateFromCatalog=(item,catalog)=>{
    const key=norm(item.title||item.titleGuess||item.topicTitle);
    const W=catalog.works.get(key)||null;
    const L=catalog.links.get(key)||{};
    const out={...item,links:{...L,...(item.links||{})}};
    if(W){
      if(!out.image&&W.image)out.image=W.image;
      if(!out.director&&W.director)out.director=W.director;
      if(!out.year&&W.year)out.year=W.year;
      if(!out.genre&&W.genre)out.genre=W.genre;
      out.workId=out.workId||W.id||'';
      out.ratings={
        ...(W.ratings||{}),
        ...(out.ratings||{})
      };
    }
    return out;
  };
  const ensureStyle=()=>{
    if(document.getElementById('selectionTvPrivateUploadsStyle'))return;
    const s=document.createElement('style');s.id='selectionTvPrivateUploadsStyle';s.textContent=`
      .jellyfin-private-uploads-page{--section:#76563e}
      .jellyfin-private-upload .private-topic-title{font:6.4pt/1.35 var(--sans);color:var(--muted);margin-top:1.5mm;overflow-wrap:anywhere}
      .jellyfin-private-upload .private-topic-title b{color:var(--section);text-transform:uppercase;letter-spacing:.05em}
      .jellyfin-private-upload .private-source{font:700 6.5pt var(--sans);color:var(--section);letter-spacing:.04em;text-transform:uppercase;margin-bottom:1mm}
      .jellyfin-private-upload .private-overview{margin-top:1.5mm}
      .jellyfin-private-upload .private-unresolved{display:flex;width:29mm;height:43mm;align-items:flex-end;padding:2.5mm;background:#172f43;color:white;font:700 8pt/1.15 var(--serif)}
      .jellyfin-private-note{margin-top:3mm;padding:2.5mm 3.5mm;border-left:.65mm solid var(--section);background:var(--section-soft);font:7.5pt/1.4 var(--serif)}
      @media screen and (max-width:680px){.jellyfin-private-upload .private-topic-title{font-size:9pt}.jellyfin-private-upload .private-source{font-size:9pt}}
    `;document.head.append(s);
  };
  const saveControl=(box,item)=>{
    const STORE='selectionTV_saved_v1';
    const key=norm(item.title);
    const load=()=>{try{return JSON.parse(localStorage.getItem(STORE)||'{}')}catch{return {}}};
    const save=o=>{try{localStorage.setItem(STORE,JSON.stringify(o))}catch{}};
    const b=document.createElement('button');b.type='button';b.className='save';
    const refresh=()=>{const x=load()[key],on=!!x&&(x.status||'a-recuperer')==='a-recuperer';b.textContent=on?'✓ À récupérer':'＋ À récupérer';b.classList.toggle('saved',on)};
    b.onclick=()=>{
      const all=load();
      if(all[key]&&(all[key].status||'a-recuperer')==='a-recuperer')delete all[key];
      else all[key]={title:item.title,context:'Vos Uploads · dernières 24 h',badge:'UPLOAD FORUM',page:document.title,url:item.topicUrl||location.href,added:new Date().toISOString(),status:'a-recuperer'};
      save(all);refresh();
    };
    refresh();box.append(b);
    window.SelectionTVSeen?.attach(box,item.title,()=>({title:item.title,context:'Vos Uploads · dernières 24 h',badge:'UPLOAD FORUM',url:item.topicUrl||location.href}));
  };
  const makeCard=(item,index)=>{
    const article=document.createElement('article');
    article.className='platform has-poster jellyfin-private-upload';
    article.dataset.title=item.title||item.titleGuess||item.topicTitle||'';
    article.dataset.privateJellyfin='1';
    if(Number.isInteger(index))article.dataset.privateIndex=String(index);
    if(item.workId)article.dataset.workId=item.workId;

    const imgUrl=safeUrl(item.image);
    if(imgUrl){
      const img=document.createElement('img');img.className='platform-poster';img.src=imgUrl;img.alt='Affiche de '+article.dataset.title;img.loading='lazy';
      img.onerror=()=>{img.remove();if(!article.querySelector('.private-unresolved')){const fb=document.createElement('div');fb.className='private-unresolved';fb.textContent=article.dataset.title||'Film à identifier';article.prepend(fb)}};
      article.append(img);
    }else{
      const fb=document.createElement('div');fb.className='private-unresolved';fb.textContent=article.dataset.title||'Film à identifier';article.append(fb);
    }

    const copy=document.createElement('div');copy.className='platform-copy';
    const source=document.createElement('div');source.className='private-source';
    source.textContent='Upload forum'+(item.activityAt?' · '+fmtDate(item.activityAt):'');
    copy.append(source);

    const h3=document.createElement('h3');h3.textContent=article.dataset.title;copy.append(h3);

    const bits=[];
    if(item.director)bits.push('Réalisation : '+item.director);
    if(item.year)bits.push(String(item.year));
    if(item.genre)bits.push(item.genre);
    if(item.quality)bits.push(item.quality);
    if(bits.length){const meta=document.createElement('div');meta.className='work-meta';meta.textContent=bits.join(' · ');copy.append(meta)}

    const rbox=ratingBox(item.ratings,item.links||{});
    if(rbox)copy.append(rbox);

    if(item.overview){const p=document.createElement('p');p.className='private-overview';p.textContent=item.overview;copy.append(p)}

    const original=document.createElement('div');original.className='private-topic-title';
    original.innerHTML='<b>Sujet</b> · '+esc(item.topicTitle||'');
    copy.append(original);

    const actions=document.createElement('div');actions.className='program-actions';
    const V=window.SELECTION_TV_VERIFIED_LINKS?.[norm(article.dataset.title)]||{};
    const links={...(item.links||{})};
    if(!links.imdb&&V.imdb)links.imdb=V.imdb;
    if(!links.sc&&V.sc)links.sc=V.sc;
    if(!links.allocine&&V.allocine)links.allocine=V.allocine;
    [
      ['topic','Voir le topic',item.topicUrl,'official'],
      ['allocine','AlloCiné',links.allocine,''],
      ['imdb','IMDb',links.imdb,''],
      ['sc','SensCritique',links.sc,''],
      ['tmdb','TMDb',links.tmdb,'']
    ].forEach(([,label,url,cls])=>{const a=makeLink(label,url,cls);if(a)actions.append(a)});

    if(item.jellyfinItemId){
      const j=document.createElement('div');j.className='jellyfin-actions';
      const badge=document.createElement('span');badge.className='jellyfin-pill';badge.textContent='Dans Jellyfin';j.append(badge);
      const open=document.createElement('button');open.type='button';open.className='jellyfin-open';open.textContent='Ouvrir dans Jellyfin';
      open.onclick=()=>PARENT.postMessage({type:'selection-tv:jellyfin-open',itemId:item.jellyfinItemId},TARGET_ORIGIN);
      j.append(open);actions.append(j);
    }

    saveControl(actions,item);
    copy.append(actions);
    article.append(copy);
    return article;
  };
  const removeOld=()=>{
    document.querySelectorAll('.jellyfin-private-uploads-page').forEach(x=>x.remove());
    document.querySelectorAll('.toc-link[data-jellyfin-private="1"]').forEach(x=>x.remove());
  };
  const addToc=()=>{
    const groups=[...document.querySelectorAll('#sommaire .toc-group')];
    const group=groups.find(g=>g.querySelector('.toc-link[href$="-selection"]'))||groups.at(-1);
    if(!group||document.querySelector('#sommaire [data-jellyfin-private="1"]'))return;
    const a=document.createElement('a');a.className='toc-link';a.href='#jellyfin-uploads-1';a.dataset.jellyfinPrivate='1';
    a.innerHTML='<span class="toc-label">Vos Uploads<span class="toc-sub">24 dernières heures · privé Jellyfin</span></span><span class="toc-page">Jellyfin</span>';
    group.append(a);
  };
  let renderVersion=0;
  let awaitingPrivate=false,handshakeVersion=0,handshakeTimers=[];
  const stopPrivateHandshake=()=>{
    awaitingPrivate=false;handshakeVersion++;
    handshakeTimers.forEach(clearTimeout);handshakeTimers=[];
  };
  const requestPrivateReady=()=>{
    if(awaitingPrivate)PARENT.postMessage({type:'selection-tv:jellyfin-private-ready',version:1},TARGET_ORIGIN);
  };
  const startPrivateHandshake=(retry=false)=>{
    stopPrivateHandshake();awaitingPrivate=true;
    const version=handshakeVersion;
    if(retry)PARENT.postMessage({type:'selection-tv:jellyfin-private-retry',version:1},TARGET_ORIGIN);
    requestPrivateReady();
    // Installed shells predating S42 have only the original ready message.
    // Their view/API may become usable after every old startup timer expired.
    // Retry that handshake with bounded backoff, without fetching private data
    // from this public iframe or duplicating the parent's in-flight request.
    // Keep the early steps close together: an API ready just after the parent's
    // last startup timer (3.2 s) must not wait for the eight-second message.
    [500,1800,3500,5500,8000,20000,45000,90000].forEach(delay=>{
      handshakeTimers.push(setTimeout(()=>{
        if(version!==handshakeVersion||!awaitingPrivate)return;
        if(delay===8000)renderStatus('waiting','Le flux privé est toujours en attente. Le serveur peut encore le préparer. Vous pouvez réessayer si l’attente persiste.');
        requestPrivateReady();
      },delay));
    });
  };
  const retryControl=()=>{
    const retry=document.createElement('button');retry.type='button';retry.className='private-retry';retry.textContent='Réessayer';
      retry.onclick=()=>{
        renderStatus('loading','Actualisation du flux privé des dernières 24 heures…');
        startPrivateHandshake(true);
      };return retry;
  };
  const renderStatus=(state,message)=>{
    const existing=[...document.querySelectorAll('.jellyfin-private-uploads-page')].find(page=>page.querySelector('.jellyfin-private-upload'));
    if(existing&&['loading','error','waiting'].includes(state)){
      existing.dataset.privateState=state;
      let note=existing.querySelector('.private-load-status');
      if(!note){note=document.createElement('p');note.className='jellyfin-private-note private-load-status';note.setAttribute('role','status');existing.querySelector('.platform-grid')?.before(note)}
      note.textContent=message+' Le dernier flux reçu reste affiché.';
      if(state==='loading')existing.querySelector('.private-retry')?.remove();
      else if(!existing.querySelector('.private-retry'))existing.querySelector('.footer')?.before(retryControl());
      return;
    }
    // The parent resends its last status on every handshake. Rebuilding an
    // identical section between press and release would swallow the click on
    // « Réessayer », because the pressed button would no longer exist.
    const current=document.querySelector('.jellyfin-private-uploads-page');
    if(!existing&&current?.dataset.privateState===state&&current.dataset.privateMessage===message)return;
    removeOld();ensureStyle();addToc();
    const book=document.querySelector('.book');if(!book)return;
    const page=document.createElement('section');page.className='page jellyfin-private-uploads-page';
    page.id='jellyfin-uploads-1';page.dataset.privateState=state;page.dataset.privateMessage=message;
    const top=document.createElement('div');top.className='topbar';top.innerHTML='Vos Uploads<span class="issue">Rubrique privée Jellyfin</span>';page.append(top);
    const title=document.createElement('div');title.className='h1';title.textContent='Vos Uploads';page.append(title);
    const note=document.createElement('p');note.className='jellyfin-private-note';note.textContent=message;note.setAttribute('role','status');page.append(note);
    if(state!=='loading'){
      page.append(retryControl());
    }
    const footer=document.createElement('div');footer.className='footer';footer.innerHTML='<span>Flux privé · actualisation Jellyfin</span><span>J</span>';page.append(footer);
    const method=book.querySelector('#methode');method?book.insertBefore(page,method):book.append(page);
  };
  const patchPrivate=(items,changedIndex)=>{
    const cards=[...document.querySelectorAll('.jellyfin-private-upload[data-private-index]')];
    if(cards.length!==items.length)return false;

    const indexes=Number.isInteger(changedIndex)
      ? [changedIndex]
      : items.map((_,index)=>index);

    indexes.forEach(index=>{
      const item=items[index];
      const current=document.querySelector('.jellyfin-private-upload[data-private-index="'+index+'"]');
      if(!current||!item)return;

      const existingJellyfin=current.querySelector('.jellyfin-actions');
      const replacement=makeCard(item,index);

      // The general Jellyfin bridge may have found this title independently
      // from the private metadata pass. Keep that verified local-library
      // action instead of erasing it during progressive metadata updates.
      if(existingJellyfin&&!replacement.querySelector('.jellyfin-actions')){
        replacement.querySelector('.program-actions')?.append(existingJellyfin);
      }

      current.replaceWith(replacement);
    });
    return true;
  };

  const renderPrivate=async payload=>{
    const version=++renderVersion;stopPrivateHandshake();
    if(payload.state==='loading'){
      renderStatus('loading',payload.pending?'Le serveur continue de préparer le flux privé. Cette actualisation prend plus de temps que prévu.':'Connexion au flux privé des dernières 24 heures…');return;
    }
    if(payload.state==='error'){
      renderStatus('error',payload.errorCode==='forum_authentication_failed'
        ?'Connexion au forum refusée. Vérifiez la configuration et l’accès du compte Forumactif, puis réessayez.'
        :'Le flux privé est momentanément indisponible. Réessayez ou actualisez la page Jellyfin.');return;
    }
    const hours=Math.max(1,Math.min(168,Number(payload.windowHours)||24));
    const cutoff=Date.now()-hours*60*60*1000;
    const futureGrace=Date.now()+10*60*1000;
    const raw=(payload.items||[]).filter(x=>{
      if(!x||(x.title||x.titleGuess||x.topicTitle)==null)return false;
      const value=x.activityAt||x.ActivityAt||'';
      const at=Date.parse(value);
      return Number.isFinite(at)&&at>=cutoff&&at<=futureGrace;
    });
    if(!raw.length){
      renderStatus('empty',(payload.items||[]).length?
        'Le flux a été reçu, mais aucune entrée datée ne peut être retenue dans les dernières 24 heures.':
        'Aucun upload des dernières 24 heures n’a été transmis par Jellyfin.');
      document.dispatchEvent(new CustomEvent('selectiontv:privateuploadsrendered',{detail:{count:0,phase:payload.phase||''}}));
      return;
    }
    const patchAll=!privateDataSettled;
    const catalog=await privateDataReady;if(version!==renderVersion)return;
    const items=raw.map(x=>hydrateFromCatalog(x,catalog));
    document.querySelectorAll('.private-load-status,.private-retry').forEach(note=>note.remove());
    document.querySelectorAll('.jellyfin-private-uploads-page').forEach(page=>page.dataset.privateState='ready');

    if(payload.phase!=='provisional' && patchPrivate(items,!patchAll&&Number.isInteger(payload.changedIndex)?payload.changedIndex:null)){
      document.dispatchEvent(new CustomEvent('selectiontv:privateuploadsrendered',{detail:{count:items.length,phase:payload.phase||''}}));
      return;
    }

    removeOld();
    ensureStyle();addToc();
    const book=document.querySelector('.book');if(!book)return;
    const methodPage=book.querySelector('#methode');
    const perPage=4;
    for(let start=0,pageNo=1;start<items.length;start+=perPage,pageNo++){
      const page=document.createElement('section');
      page.className='page jellyfin-private-uploads-page';page.dataset.privateState='ready';
      page.id='jellyfin-uploads-'+pageNo;
      const top=document.createElement('div');top.className='topbar';top.innerHTML='Vos Uploads<span class="issue">Rubrique privée Jellyfin</span>';page.append(top);
      const kicker=document.createElement('div');kicker.className='kicker';kicker.textContent='Disponibilités récentes';page.append(kicker);
      const h=document.createElement('div');h.className='h1';h.textContent=pageNo===1?'Les uploads des dernières 24 heures':'Vos Uploads — suite';page.append(h);
      const deck=document.createElement('div');deck.className='deck';deck.textContent='Les sujets récents du forum sont identifiés comme œuvres et enrichis par les métadonnées disponibles dans Jellyfin.';page.append(deck);
      const rule=document.createElement('div');rule.className='rule';page.append(rule);
      const grid=document.createElement('div');grid.className='platform-grid';items.slice(start,start+perPage).forEach((x,offset)=>grid.append(makeCard(x,start+offset)));page.append(grid);
      if(pageNo===1){
        const note=document.createElement('div');note.className='jellyfin-private-note';
        note.textContent='Cette rubrique n’existe que dans l’intégration Jellyfin. Les données du forum ne sont pas inscrites dans les fichiers publics de Sélection TV.';
        page.append(note);
      }
      const back=document.createElement('a');back.className='back-toc';back.href='#sommaire';back.textContent='↑ Sommaire';page.append(back);
      const footer=document.createElement('div');footer.className='footer';
      footer.innerHTML='<span>Flux privé · actualisation Jellyfin</span><span>J</span>';page.append(footer);
      methodPage?book.insertBefore(page,methodPage):book.append(page);
    }
    document.dispatchEvent(new CustomEvent('selectiontv:privateuploadsrendered',{detail:{count:items.length}}));
  };
  window.addEventListener('message',e=>{
    if(e.source!==PARENT||(PARENT_ORIGIN&&e.origin!==PARENT_ORIGIN)||!e.data)return;
    if(e.data.type==='selection-tv:jellyfin-private-uploads'){
      const pending=renderPrivate(e.data),version=renderVersion;
      pending.catch(()=>{if(version===renderVersion)renderStatus('error','Le flux privé n’a pas pu être affiché. Réessayez ou actualisez la page Jellyfin.')});
    }
    if(e.data.type==='selection-tv:jellyfin-ready')requestPrivateReady();
  });

  window.addEventListener('focus',requestPrivateReady);
  document.addEventListener('visibilitychange',()=>{if(document.visibilityState!=='hidden')requestPrivateReady()});

  // Explicit handshake: Plugin Pages may finish its own script before or
  // after this iframe bridge. Tell the parent exactly when private payloads
  // can safely be delivered.
  try{
    renderStatus('loading','Connexion au flux privé des dernières 24 heures…');
    startPrivateHandshake();
  }catch{}
})();
