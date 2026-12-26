import React, {useEffect, useRef, useState} from 'react';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';

export default function MapView({points=[],onSelect,resetKey='map'}) {
  const host=useRef(null),map=useRef(null),layer=useRef(null),select=useRef(onSelect),fitted=useRef(null);
  const [tileError,setTileError]=useState(false);
  select.current=onSelect;
  useEffect(()=>{
    const m=L.map(host.current,{scrollWheelZoom:false}).setView([12.9716,77.5946],14);
    map.current=m;layer.current=L.layerGroup().addTo(m);
    const tiles=L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'}).addTo(m);
    tiles.on('tileerror',()=>setTileError(true));
    m.on('click',e=>select.current?.(e.latlng));
    const resize=new ResizeObserver(()=>m.invalidateSize());resize.observe(host.current);
    return()=>{resize.disconnect();m.remove();map.current=null;};
  },[]);
  useEffect(()=>{
    if(!map.current)return;
    layer.current.clearLayers();
    const valid=points.filter(p=>Number.isFinite(p.lat)&&Number.isFinite(p.lng));
    valid.forEach(p=>{
      const icon=L.divIcon({className:'map-pin '+p.kind,html:p.kind==='rider'?'R':p.kind==='delivery'?'D':'P',iconSize:[30,30],iconAnchor:[15,15]});
      const marker=L.marker([p.lat,p.lng],{icon}).addTo(layer.current);
      const label=document.createElement('span');label.textContent=p.label;marker.bindTooltip(label,{direction:'top'});
    });
    if(valid.length&&fitted.current!==resetKey){
      map.current.fitBounds(L.latLngBounds(valid.map(p=>[p.lat,p.lng])),{padding:[35,35],maxZoom:15});fitted.current=resetKey;
    }
  },[points,resetKey]);
  return <><div className="location-map" ref={host} aria-label={onSelect?'Choose starting location on map':'Order tracking map'}/>{tileError&&<p role="status">Map tiles could not load. Check your internet connection. Location markers still use backend coordinates.</p>}</>;
}
