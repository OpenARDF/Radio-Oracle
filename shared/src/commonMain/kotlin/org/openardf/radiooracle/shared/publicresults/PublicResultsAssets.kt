/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

/** Event and series pages use the same assets. Keep each filter local to one race. */
internal object PublicResultsAssets {
    val script = """
        'use strict';
        for (const stamp of document.querySelectorAll('footer time')) {
          const date = new Date(stamp.textContent);
          if (!Number.isNaN(date.getTime())) stamp.textContent = date.toLocaleString();
        }
        // Index each category once. A hidden runner remains eligible for comparisons.
        function prepareCategory(group) {
          const toggle = group.querySelector('.cumulative');
          if (toggle) {
            toggle.hidden = false;
            toggle.onclick = () => {
              const off = group.classList.toggle('legs-only');
              toggle.setAttribute('aria-pressed', String(off));
              toggle.textContent = (off ? 'Show' : 'Hide') + ' cumulative times';
            };
          }
          if (!HTMLElement.prototype.showPopover) return;
          const legs = new Map();
          for (const tr of group.querySelectorAll('[data-leg]')) {
            const key = tr.dataset.leg;
            if (!legs.has(key)) legs.set(key, []);
            const name = tr.closest('.detail').previousElementSibling.querySelector('button').textContent;
            legs.get(key).push({tr, name, place: tr.cells[5].textContent});
          }
          for (const entries of legs.values()) {
            if (entries.length < 2) continue;
            entries.sort((a,b) => a.place - b.place);
            for (const entry of entries) addComparison(entries, entry);
          }
        }
        function addComparison(entries, entry) {
          const cells = entry.tr.cells;
          const button = document.createElement('button');
          button.textContent = entry.place;
          button.className = 'compare';
          button.type = 'button';
          button.setAttribute('aria-label', 'Compare leg times · Place ' + entry.place);
          button.setAttribute('aria-expanded','false');
          cells[5].replaceChildren(button);
          let popup, pinned;
          function open(pin) {
            if (popup) {
              if (pin && pinned) popup.hidePopover();
              else if (pin) pinned = true;
              return;
            }
            if (!pin && document.querySelector('.comparison:popover-open')) return;
            pinned = pin;
            popup = document.createElement('div');
            popup.popover = 'auto';
            popup.className = 'comparison';
            const table = document.createElement('table');
            table.createCaption().textContent = cells[0].textContent + ' → ' + cells[1].textContent;
            const head = table.createTHead().insertRow();
            for (const title of ['Leg place','Competitor','Leg time']) {
              const th = document.createElement('th');
              th.textContent = title;
              head.append(th);
            }
            const body = table.createTBody();
            for (const item of entries) {
              const row = body.insertRow();
              if (item === entry) row.setAttribute('aria-current','true');
              for (const value of [item.place,item.name,item.tr.cells[3].textContent]) row.insertCell().textContent = value;
            }
            popup.append(table);
            popup.onpointerleave = leave;
            button.closest('.results').append(popup);
            popup.onbeforetoggle = e => {
              if (e.newState === 'closed') {
                button.setAttribute('aria-expanded','false');
                popup.remove();
                popup = null;
              }
            };
            popup.showPopover();
            const rect = button.getBoundingClientRect();
            popup.style.left = Math.max(4,Math.min(rect.right-popup.offsetWidth,innerWidth-popup.offsetWidth-8))+'px';
            popup.style.top = Math.max(4,rect.bottom+popup.offsetHeight<innerHeight ? rect.bottom : rect.top-popup.offsetHeight)+'px';
            button.setAttribute('aria-expanded','true');
          }
          button.onclick = () => open(true);
          button.onpointerenter = e => { if (e.pointerType === 'mouse') open(false); };
          const leave = e => {
            if (popup && !pinned && !popup.contains(e.relatedTarget) && !cells[5].contains(e.relatedTarget)) popup.hidePopover();
          };
          cells[5].onpointerleave = leave;
        }
        for (const panel of document.querySelectorAll('.results')) {
          const filter = panel.querySelector('.filter');
          const input = filter.querySelector('input');
          const clear = filter.querySelector('button');
          const empty = panel.querySelector('[role=status]');
          const normalize = text => text.toLocaleLowerCase().replace(/\s*,\s*/g, ',').trim();
          const categories = Array.from(panel.querySelectorAll('.category'), group => {
            const rows = Array.from(group.querySelectorAll('.runner'), row => {
              const button = row.querySelector('button');
              const detail = document.getElementById(button.getAttribute('aria-controls'));
              const fields = [...row.cells, ...detail.querySelectorAll('td[data-label]')];
              const text = normalize(fields.map(cell => cell.textContent).join(' '));
              const expand = open => {
                button.setAttribute('aria-expanded', String(open));
                detail.hidden = !open;
              };
              expand(false);
              row.querySelector('span').hidden = true;
              button.hidden = false;
              row.addEventListener('click', () => expand(detail.hidden));
              return {row, detail, text, button};
            });
            prepareCategory(group);
            const figure = group.querySelector('.course-diagram');
            return {group, rows, figure, name: normalize(group.querySelector('h4').textContent)};
          });
          function applyFilter() {
            const query = normalize(input.value);
            const pair = /^(?:\d+|f\d+|sp|b),(?:\d+|f\d+|sp|b)$/.test(query) ? ',' + query + ',' : null;
            if (HTMLElement.prototype.showPopover) panel.querySelector('.comparison:popover-open')?.hidePopover();
            let matches = 0;
            const visibleCourses = new Set();
            for (const {group, rows, figure, name} of categories) {
              let count = 0;
              for (const {row, detail, text, button} of rows) {
                const order = ',' + row.dataset.order + ',';
                const labels = ',' + normalize(row.lastElementChild.textContent) + ',';
                row.hidden = pair
                  ? !order.includes(pair) && !labels.includes(pair)
                  : !name.includes(query) && !text.includes(query);
                detail.hidden = row.hidden || button.getAttribute('aria-expanded') !== 'true';
                if (!row.hidden) count++;
              }
              group.hidden = count === 0;
              // A diagram shared by several classes follows the first visible class.
              if (figure && count) {
                const path = figure.querySelector('img').src;
                figure.hidden = visibleCourses.has(path);
                visibleCourses.add(path);
              }
              matches += count;
            }
            empty.hidden = matches > 0;
            clear.disabled = !input.value;
          }
          input.addEventListener('input', applyFilter);
          clear.addEventListener('click', () => {
            input.value = '';
            applyFilter();
            input.focus();
          });
          filter.hidden = false;
          applyFilter();
        }
    """.trimIndent()

    // Website styles are independent of WordPress themes and require no remote resources.
    val style = """
        :root{--ink:#111827;--muted:#505d6d;--line:#d8dee8;--accent:#0f4f84;--paper:#f4f6f8}
        *{box-sizing:border-box}
        [hidden]{display:none!important}
        body{margin:0;color:var(--ink);background:var(--paper);font:16px/1.45 Inter,system-ui,sans-serif;overflow-wrap:anywhere}
        main{max-width:1180px;margin:auto}
        article{container-type:inline-size}
        h1,h2,h3,h4,p,dd{margin:0}
        a{color:var(--accent)}
        a:hover{text-decoration-thickness:2px}
        :focus-visible{outline:3px solid #1769aa;outline-offset:2px}
        header,.top,.heading,.filter,details nav{display:flex;flex-wrap:wrap;align-items:center;gap:12px 20px;justify-content:space-between}
        .top{padding:10px 24px;font-size:14px;color:var(--muted)}
        header{padding:24px;background:white;border-bottom:1px solid var(--line)}
        header div{flex:1 1 250px;min-width:0}
        h1,h2{font-size:clamp(24px,4cqi,34px);line-height:1.12}
        h3{font-size:22px}
        h4{font-size:18px}
        time,small,footer{color:var(--muted);font-size:14px}
        dt,h4 span{color:var(--muted)}
        .notice,footer{margin:12px 16px}
        .notice+.panel{margin-top:12px}
        summary{cursor:pointer;background:#1769aa;color:white;padding:9px 14px;font-weight:700;border-radius:6px;width:max-content;font-size:15px}
        details nav{margin-top:12px;justify-content:flex-start;font-size:14px;gap:8px 16px}
        details[open]{flex-basis:100%}
        dl,.panel{margin:16px;background:white;border:1px solid var(--line);border-radius:8px}
        dl{display:grid;grid-template-columns:1fr 1fr}
        dl div{padding:12px 18px}
        dl div+div{border-left:1px solid var(--line)}
        dd{font-size:20px;font-weight:700}
        .panel{padding:20px}
        .awards-panel h4{margin-top:16px}
        .category,[role=status]{margin-top:24px}
        .filter{gap:6px;width:min(330px,100%);justify-content:flex-start}
        button,input{font:inherit;color:inherit;background:white;border:1px solid #8190a2;border-radius:6px;padding:6px 10px;min-height:40px}
        button{cursor:pointer}
        .filter button{font-size:14px}
        button:disabled{opacity:.6;cursor:default}
        input{max-width:100%;min-width:0;flex:1 1 150px}
        table{width:100%;border-collapse:collapse;font-variant-numeric:tabular-nums;margin-top:8px}
        th,td{padding:9px 8px;vertical-align:top;text-align:left;border-bottom:1px solid var(--line)}
        th,.splits{font-size:13px}
        th{color:var(--muted)}
        .standings{font-size:15px}
        /* Long punch sequences wrap before short column titles and race clocks. */
        .standings>thead th{overflow-wrap:normal}
        .runner td:is([data-label=Runtime],[data-label=Place],[data-label=Behind]){white-space:nowrap}
        @container (min-width:621px){
          .runner .competitor{min-width:9em}
          .runner td:is([data-label="Punch order"],[data-label="Route order"]){width:36%}
          .standings>thead th{white-space:nowrap}
        }
        .runner{cursor:pointer}
        .runner:hover{background:#f8fbff}
        .runner:has([aria-expanded=true]){background:#eef6fc}
        .competitor small{display:block}
        .route-length{display:block;white-space:normal}
        .competitor button{border-radius:0;padding:3px 0;min-height:0;border:0;background:none;color:var(--accent);font-weight:650;text-align:left}
        .competitor button:before{content:'';display:inline-block;border-block:4px solid transparent;border-left:6px solid currentColor;margin-right:6px}
        [aria-expanded=true]:before{transform:rotate(90deg)}
        .detail{background:#f6f9fc}
        .splits{background:white}
        .legs-only .splits tr>:nth-child(5){display:none}
        .compare,.cumulative{color:var(--accent);font-size:14px}
        .compare{padding:2px 6px;min-height:24px;font-weight:bold}
        .comparison{margin:0;inset:auto;padding:10px;max-width:95vw;max-height:50vh;background:white;border:1px solid var(--line);border-radius:8px;box-shadow:0 6px 24px #16233330}
        .comparison table{font-size:14px}
        .comparison [aria-current]{background:#e3f2ff}
        .ideal,.cumulative{margin-top:8px}
        .splits caption{color:var(--muted);text-align:left;font-weight:700;padding:4px 0 8px}
        .category>small{display:block}
        figure{margin:12px 0}
        figcaption{font-size:13px;color:var(--muted)}
        .course-diagram{max-width:640px}
        .course-diagram figcaption{margin:10px 0 4px}
        .course-diagram img.elevation{aspect-ratio:640/198}
        .split-body{display:grid;align-items:start;gap:12px;grid-template-columns:minmax(0,1fr)}
        @container (min-width:900px){
          .split-body:has(.runner-route){grid-template-columns:minmax(0,3fr) minmax(0,2fr)}
        }
        /* Reserve the SVG viewBox before lazy loading so a runner stays under a tap. */
        img{aspect-ratio:1000/720;width:100%;max-width:700px;display:block;border:1px solid var(--line)}
        @container (max-width:620px){
          header{padding:16px}
          .panel{margin:8px 6px;padding:12px}
          dl{margin:8px 6px}
          .standings,.standings>tbody,.detail,.detail>td{display:block}
          .standings>thead{position:absolute;clip-path:inset(50%);width:1px;height:1px;overflow:hidden}
          .runner,.winner{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));padding:6px 0;border-bottom:1px solid var(--line)}
          .runner>td,.winner>td{padding:3px 6px;border:0}
          .standings>tbody>tr>td[data-label]:before{content:attr(data-label);display:block;color:var(--muted);font-size:12px}
          .competitor{grid-column:1/-1;grid-row:1}
          .competitor button{min-height:40px}
          .detail>td{padding:4px 0}
          .splits :is(td,th){font-size:12px;padding:6px 2px}
        }
        @container (max-width:420px){
          .splits,.splits tbody,.splits caption{display:block}
          .splits thead{position:absolute;clip-path:inset(50%);width:1px;height:1px;overflow:hidden}
          .splits tbody tr{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));padding:4px;border-top:1px solid var(--line)}
          .splits td{padding:2px 4px;border:0;font-size:13px}
          .splits td:before{content:attr(data-label);display:block;color:var(--muted);font-size:11px}
        }
        @media print{.top,.filter,details,footer{display:none}.panel{padding:0;margin:0;border:0}}
    """.trimIndent()
}
