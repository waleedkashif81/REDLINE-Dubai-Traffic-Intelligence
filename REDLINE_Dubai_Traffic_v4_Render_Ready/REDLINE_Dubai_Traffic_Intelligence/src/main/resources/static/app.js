const API = "/api";
const $ = id => document.getElementById(id);
let dashboardData = null, currentPage = 0, pageTotal = 0, map = null, markerLayer = null, streetTiles = null, darkTiles = null;
let charts = {};
let adminKey = null;
const pageNames = {overview:"Overview",incidents:"Traffic incidents",analytics:"Analytics",risk:"Road risk",developers:"Project information"};
const fmtDate = value => value ? new Date(value).toLocaleString() : "—";
const esc = value => String(value ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
function toast(message){const t=$("toast");t.textContent=message;t.classList.add("show");clearTimeout(toast.timer);toast.timer=setTimeout(()=>t.classList.remove("show"),3200)}
async function request(url, options={}){
  const method=(options.method||"GET").toUpperCase();
  const send=()=>{const headers=new Headers(options.headers||{});if(method!=="GET"&&adminKey)headers.set("X-REDLINE-ADMIN-KEY",adminKey);return fetch(API+url,{...options,headers})};
  let response=await send();
  if(response.status===401&&method!=="GET"){
    const entered=window.prompt("This action is protected. Enter the REDLINE admin key:");
    if(entered===null)throw new Error("Action cancelled.");
    adminKey=entered;
    response=await send();
    if(response.status===401){adminKey=null;throw new Error("Incorrect admin key. No changes were made.");}
  }
  if(!response.ok){let message="Request failed";try{const b=await response.json();message=b.message||b.error||message}catch{}throw new Error(message)}
  return response.status===204?null:response.json();
}
function showPage(page){Object.keys(pageNames).forEach(key=>$(`page-${key}`).classList.toggle("active",key===page));document.querySelectorAll(".nav-item").forEach(b=>b.classList.toggle("active",b.dataset.page===page));$("pageTitle").textContent=pageNames[page]||"REDLINE";$("sidebar").classList.remove("pinned");if(page==="incidents")loadIncidents();if(page==="analytics"||page==="risk")loadDashboard();if(page==="overview")setTimeout(()=>map?.invalidateSize(),100)}
document.querySelectorAll(".nav-item").forEach(b=>b.addEventListener("click",()=>{showPage(b.dataset.page);b.blur()}));
document.querySelectorAll("[data-goto]").forEach(b=>b.addEventListener("click",()=>showPage(b.dataset.goto)));
$("sidebarToggle").addEventListener("click",function(){$("sidebar").classList.toggle("pinned");this.blur()});

function initMap(){
  if(!window.L){$("riskMap").innerHTML='<div class="map-loading">Map library could not load. Check your internet connection and refresh.</div>';return;}
  map=L.map("riskMap",{zoomControl:true,scrollWheelZoom:true}).setView([25.2048,55.2708],10);
  streetTiles=L.tileLayer("https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}",{maxZoom:19,attribution:'Tiles &copy; <a href="https://www.esri.com/" target="_blank" rel="noopener">Esri</a>, HERE, Garmin, FAO, NOAA, USGS, &copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap contributors</a>'});
  darkTiles=L.tileLayer("https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png",{subdomains:"abcd",maxZoom:20,attribution:'&copy; OpenStreetMap &copy; CARTO'});
  satelliteTiles=L.tileLayer("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",{maxZoom:19,attribution:'Tiles &copy; Esri'});
  transportTiles=L.tileLayer("https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/{z}/{y}/{x}",{maxZoom:19,opacity:.9,attribution:'Transportation overlay &copy; Esri'});
  streetTiles.addTo(map);markerLayer=L.layerGroup().addTo(map);
  document.querySelectorAll(".map-layer").forEach(btn=>btn.addEventListener("click",()=>{
    document.querySelectorAll(".map-layer").forEach(x=>x.classList.toggle("active",x===btn));
    [streetTiles,darkTiles,satelliteTiles,transportTiles].forEach(layer=>{if(layer&&map.hasLayer(layer))map.removeLayer(layer)});
    if(btn.dataset.layer==="dark") darkTiles.addTo(map);
    else if(btn.dataset.layer==="satellite"){satelliteTiles.addTo(map);transportTiles.addTo(map)}
    else streetTiles.addTo(map);
  }));
  setTimeout(()=>map.invalidateSize(),250);
}
function renderMap(data){
  if(!map||!markerLayer)return;
  markerLayer.clearLayers();const roads=(data.mapRoads||[]).filter(r=>Number.isFinite(r.latitude)&&Number.isFinite(r.longitude));
  roads.forEach((r,index)=>{
    const score=Number(r.riskScore||0), max=Math.max(1,...roads.map(x=>Number(x.riskScore||0)));
    const tone=score/max>.66?"critical":score/max>.30?"medium":"low";
    const marker=L.marker([r.latitude,r.longitude],{icon:L.divIcon({className:"",html:`<span class="risk-pin ${tone}">${esc(index+1)}</span>`,iconSize:[31,31],iconAnchor:[15,15]})});
    const roadId=r.roadId?`Road ID: ${esc(r.roadId)}<br>`:"";
    marker.bindPopup(`<b>${esc(r.roadName)}</b><br>${roadId}Risk score: <b>${score}</b><br>Critical: ${r.critical} · Medium: ${r.medium} · Low: ${r.low}<br>Total records: ${r.total}<br><small>Map number ${index+1} is the current risk-rank marker.</small>`);
    marker.bindTooltip(`${index+1}. ${r.roadName} · R ${score}`,{direction:"top",offset:[0,-14]});marker.addTo(markerLayer);
  });
  $("mappedStatus").textContent=`${roads.length} road groups mapped · ${Number(data.mappedIncidents||0).toLocaleString()} geocoded records`;
  if(roads.length){const bounds=L.latLngBounds(roads.map(r=>[r.latitude,r.longitude]));map.fitBounds(bounds.pad(.12),{maxZoom:12});}
  else map.setView([25.2048,55.2708],10);
}
function createChart(id,type,data,options={}){if(!$(id)||!window.Chart)return;if(charts[id])charts[id].destroy();const ctx=$(id).getContext("2d");charts[id]=new Chart(ctx,{type,data,options:{responsive:true,maintainAspectRatio:false,plugins:{legend:{labels:{color:"#aeb9c8",boxWidth:10,font:{size:9}}},tooltip:{enabled:true}},scales:type==="doughnut"?{}:{x:{ticks:{color:"#8593a5",font:{size:8}},grid:{color:"#253143"}},y:{ticks:{color:"#8593a5",font:{size:8}},grid:{color:"#253143"}}},...options}})}
function drawCharts(d){
  const sev=d.bySeverity||{};const severityLabels=["Critical","Medium","Low","Unclassified"];
  const sevData={labels:severityLabels,datasets:[{data:severityLabels.map(k=>sev[k]||0),backgroundColor:["#ec4054","#e2ac54","#47b88e","#667487"],borderColor:"#101722",borderWidth:3,hoverOffset:8}]};
  createChart("severityChart","doughnut",sevData,{cutout:"68%",plugins:{legend:{position:"bottom",labels:{color:"#aeb9c8",boxWidth:8,font:{size:8},padding:10}}}});
  createChart("severityChartLarge","doughnut",sevData,{cutout:"64%",plugins:{legend:{position:"bottom",labels:{color:"#aeb9c8",boxWidth:10,font:{size:9},padding:15}}}});
  const hours=d.byHour||[];const hourLabels=hours.map(x=>x.hour);const hourValues=hours.map(x=>x.count);
  const hourData={labels:hourLabels,datasets:[{label:"Incidents",data:hourValues,borderColor:"#ed4357",backgroundColor:"#ed435733",fill:true,tension:.35,pointRadius:2,pointHoverRadius:5}]};
  createChart("hourChart","line",hourData,{plugins:{legend:{display:false}}});createChart("hourChartLarge","line",hourData,{plugins:{legend:{display:false}}});
  const types=Object.entries(d.byType||{}).sort((a,b)=>b[1]-a[1]).slice(0,10);
  createChart("typeChart","bar",{labels:types.map(x=>x[0]),datasets:[{label:"Records",data:types.map(x=>x[1]),backgroundColor:"#e14356",borderRadius:4}]},{indexAxis:"y",plugins:{legend:{display:false}},scales:{x:{beginAtZero:true,ticks:{color:"#8593a5",font:{size:8}},grid:{color:"#253143"}},y:{ticks:{color:"#aeb9c8",font:{size:8}},grid:{display:false}}}});
  const roads=(d.topRoads||[]).slice(0,8).reverse();const roadData={labels:roads.map(x=>x.roadName),datasets:[{label:"Risk score",data:roads.map(x=>x.riskScore),backgroundColor:"#e14356",borderRadius:4}]};
  createChart("roadChartSmall","bar",roadData,{indexAxis:"y",plugins:{legend:{display:false}},scales:{x:{beginAtZero:true,ticks:{color:"#8593a5",font:{size:8}},grid:{color:"#253143"}},y:{ticks:{color:"#aeb9c8",font:{size:8}},grid:{display:false}}}});
  createChart("roadChart","bar",roadData,{indexAxis:"y",plugins:{legend:{display:false}},scales:{x:{beginAtZero:true,ticks:{color:"#8593a5",font:{size:8}},grid:{color:"#253143"}},y:{ticks:{color:"#aeb9c8",font:{size:9}},grid:{display:false}}}});
  const months=Object.entries(d.byMonth||{}).sort((a,b)=>a[0].localeCompare(b[0]));
  const monthData={labels:months.map(x=>x[0]),datasets:[{label:"Incidents",data:months.map(x=>x[1]),borderColor:"#5bc5d4",backgroundColor:"#5bc5d433",fill:true,tension:.28,pointRadius:2,pointHoverRadius:5}]};
  createChart("monthChartLarge","line",monthData,{plugins:{legend:{display:false}}});
}
function renderTopRoads(data){const rows=(data.topRoads||[]).slice(0,5);$("topRoads").innerHTML=rows.length?rows.map((r,i)=>`<div class="road-rank"><span class="rank-no">${String(i+1).padStart(2,"0")}</span><div class="road-name" title="${esc(r.roadName)}">${esc(r.roadName)}<small>${r.total} records · C ${r.critical} / M ${r.medium} / L ${r.low}</small></div><strong>${r.riskScore}</strong></div>`).join(""):'<p class="empty-state">No classified road records yet. Import the official CSV to calculate scores.</p>'}
function renderRiskTable(data){const hotspots=new Set((data.hotspots||[]).map(x=>String(x.roadName).toLowerCase()));const rows=data.topRoads||[];$("riskRows").innerHTML=rows.length?rows.map((r,i)=>`<tr><td>${String(i+1).padStart(2,"0")}</td><td class="road-cell">${esc(r.roadName)}</td><td>${esc(r.roadId||"—")}</td><td>${r.critical}</td><td>${r.medium}</td><td>${r.low}</td><td>${r.total}</td><td><b class="risk-score">${r.riskScore}</b></td><td>${hotspots.has(String(r.roadName).toLowerCase())?'<span class="severity critical">HOTSPOT</span>':'<span class="severity unclassified">—</span>'}</td></tr>`).join(""):'<tr><td colspan="9">No road data to rank.</td></tr>';const ratio=data.roads?Math.round((data.mappedRoads/data.roads)*100):0;$("mapCoverageMetric").textContent=ratio+"%"}
async function loadDashboard(){try{const d=await request("/dashboard");dashboardData=d;$("totalMetric").textContent=Number(d.total||0).toLocaleString();$("criticalMetric").textContent=Number(d.critical||0).toLocaleString();$("roadsMetric").textContent=Number(d.roads||0).toLocaleString();$("hotspotsMetric").textContent=Number((d.hotspots||[]).length).toLocaleString();$("dateRange").textContent=d.total?`${d.fromDate} to ${d.toDate} · ${Number(d.mappedIncidents||0).toLocaleString()} with coordinates`:"No dataset loaded";$("datasetStatus").textContent=d.total?`${Number(d.total).toLocaleString()} CSV RECORDS`:"AWAITING OFFICIAL CSV";$("updateTime").textContent=d.total?`${d.fromDate} — ${d.toDate}`:"NO DATASET LOADED";renderMap(d);renderTopRoads(d);renderRiskTable(d);drawCharts(d);
    const q=d.dataQuality||{};$("qualitySeverity").textContent=`${q.severityCoveragePercent||0}%`;
    $("qualityCoordinates").textContent=`${q.coordinateCoveragePercent||0}%`;
    $("qualityLocations").textContent=`${q.locationCoveragePercent||0}%`;
    $("qualityUnclassified").textContent=Number(q.unclassifiedRecords||0).toLocaleString();
    $("qualityNote").textContent=d.total?"Coverage is calculated from the imported records; missing values are not invented.":"Import a verified CSV to calculate data-quality coverage.";}catch(e){toast(e.message)}}

async function loadIncidents(){try{const q=encodeURIComponent($("searchInput").value||"");const sort=encodeURIComponent($("sortSelect").value);const size=Number($("pageSize").value);const data=await request(`/incidents?page=${currentPage}&size=${size}&sort=${sort}&q=${q}`);pageTotal=data.total;$("recordCount").textContent=`${Number(data.total).toLocaleString()} records`;$("pageInfo").textContent=`Page ${currentPage+1} · showing ${data.items.length} of ${Number(data.total).toLocaleString()}`;$("prevPage").disabled=currentPage<=0;$("nextPage").disabled=(currentPage+1)*size>=data.total;$("incidentRows").innerHTML=data.items.length?data.items.map(i=>`<tr><td class="road-cell">${esc(i.roadName||i.location)}</td><td>${esc(i.type)}</td><td><span class="severity ${String(i.severity||"unclassified").toLowerCase()}">${esc(i.severity)}</span></td><td>${fmtDate(i.occurredAt)}</td><td>${i.latitude!=null&&i.longitude!=null?`${Number(i.latitude).toFixed(4)}, ${Number(i.longitude).toFixed(4)}`:"—"}</td><td title="${esc(i.description)}">${esc((i.description||"—").slice(0,70))}</td><td><button class="delete-btn" data-delete="${i.id}">Delete</button></td></tr>`).join(""):'<tr><td colspan="7">No matching records found.</td></tr>';document.querySelectorAll("[data-delete]").forEach(b=>b.addEventListener("click",async()=>{if(!confirm("Delete this record from the CSV file?"))return;try{await request(`/incidents/${b.dataset.delete}`,{method:"DELETE"});toast("Record deleted from CSV");await loadDashboard();await loadIncidents()}catch(e){toast(e.message)}}))}catch(e){toast(e.message)}}
$("searchInput").addEventListener("input",()=>{currentPage=0;clearTimeout(loadIncidents.timer);loadIncidents.timer=setTimeout(loadIncidents,250)});
$("sortSelect").addEventListener("change",()=>{currentPage=0;loadIncidents()});$("pageSize").addEventListener("change",()=>{currentPage=0;loadIncidents()});$("prevPage").addEventListener("click",()=>{if(currentPage>0){currentPage--;loadIncidents()}});$("nextPage").addEventListener("click",()=>{const size=Number($("pageSize").value);if((currentPage+1)*size<pageTotal){currentPage++;loadIncidents()}});

function calcRisk(){const c=Math.max(0,Math.floor(Number($("calcC").value)||0)),m=Math.max(0,Math.floor(Number($("calcM").value)||0)),l=Math.max(0,Math.floor(Number($("calcL").value)||0));$("calcResult").textContent=3*c+2*m+l}
["calcC","calcM","calcL"].forEach(id=>$(id).addEventListener("input",calcRisk));
function openModal(){$("incidentForm").reset();$("incidentForm").elements.occurredAt.value=new Date().toISOString().slice(0,16);$("modalBackdrop").classList.add("show")}
function closeModal(){$("modalBackdrop").classList.remove("show")}
$("addIncident").addEventListener("click",openModal);$("closeModal").addEventListener("click",closeModal);$("cancelModal").addEventListener("click",closeModal);$("modalBackdrop").addEventListener("click",e=>{if(e.target===$("modalBackdrop"))closeModal()});
$("incidentForm").addEventListener("submit",async e=>{e.preventDefault();const f=new FormData(e.target),data=Object.fromEntries(f.entries());data.latitude=data.latitude?Number(data.latitude):null;data.longitude=data.longitude?Number(data.longitude):null;try{await request("/incidents",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(data)});closeModal();toast("Record saved to the CSV file");await loadDashboard();showPage("incidents")}catch(err){toast(err.message)}});
$("csvFile").addEventListener("change",async e=>{const file=e.target.files[0];if(!file)return;const form=new FormData();form.append("file",file);toast("Importing CSV. Large files may take a moment to process.");try{const result=await request("/import",{method:"POST",body:form});toast(`Imported ${Number(result.count).toLocaleString()} records · ${Number(result.mapped).toLocaleString()} mapped · ${Number(result.unclassified||0).toLocaleString()} unclassified`);currentPage=0;await loadDashboard();await loadIncidents()}catch(err){toast(err.message)}finally{e.target.value=""}});

initMap();calcRisk();loadDashboard();
