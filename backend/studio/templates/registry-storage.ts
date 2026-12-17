import model from './model.json';
import {empty,type Data,type Entry} from './logic';
import {invalid,type Field} from './fields';

const entity=model.sage.entities[0];
const fields=entity.fields as Field[];
const key='studio:registry:1:'+model.key+':'+model.layout;
function valid(rows:unknown):rows is Entry[] {
  return Array.isArray(rows) && rows.every(row=>typeof row?.id==='string' && !!row.id &&
    Array.isArray(row.values) && row.values.length===fields.length &&
    fields.every((f,i)=>typeof row.values[i]==='string' && !invalid(f,row.values[i]))) &&
    new Set(rows.map(row=>row.id)).size===rows.length;
}
export function load():Data {
  const data=empty();
  try {
    const rows:unknown=JSON.parse(localStorage.getItem(key)??'[]');
    if(valid(rows))data.lists[entity.id]=rows;
  } catch { /* Keep the editor usable when storage is denied. */ }
  return data;
}
export function save(data:Data) {
  const rows=data.lists[entity.id]??[];
  if(!valid(rows))throw Error('Invalid record.');
  localStorage.setItem(key,JSON.stringify(rows));
}
