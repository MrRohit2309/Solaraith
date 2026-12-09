import { useEffect, useState } from 'react';
import { empty, borrow, checkout, toggle, quantity, stock, total, type Data, type Item } from './logic';
import { load, save } from './storage';
import { Records, money, type Props } from './Records';
import model from './model.json';
import items from './items.json';

const has=(id:string)=>(model.modules as string[]).includes(id);
const labels:Record<string,string>={catalog:has('loans')?'Catalogue':'Shop',cart:'Cart',orders:'Orders',wishlist:'Wishlist',loans:'My library',bookings:'Bookings',board:'Task board',ledger:'Transactions',events:'Events',menu:'Menu',profile:'About me',contact:'Contact',dashboard:'Overview'};
const collections:{name:string;fields:string[];states?:string[]}[]=model.collections;
collections.forEach((c,i)=>labels['records-'+i]=c.name);
function Catalog({page,data,update}:Props) {
  const [q,search]=useState('');
  const [cat,filter]=useState('');
  const [price,limit]=useState('');
  const [sort,order]=useState('');
  const [pay,setPay]=useState(false);
  const list=(items as Item[]).filter(i=>page==='cart'?data.cart[i.name]:page==='loans'?data.loans.includes(i.name)||data.holds.includes(i.name):
    (page!=='wishlist'||data.wishes.includes(i.name)) && (!cat||i.category===cat) && (!price||i.price<=+price) &&
    [i.name,i.subtitle,i.category].join(' ').toLowerCase().includes(q.toLowerCase()));
  if(sort) list.sort((a,b)=>sort==='price'?a.price-b.price:a.name.localeCompare(b.name));
  if(page==='orders') return <>{!data.orders.length&&<p>No orders yet.</p>}{data.orders.map((o,i)=><article key={i}><h3>Order {i+1} · {money(o.total)}</h3>{o.items}</article>)}</>;
  return <>
    {page!=='cart'&&page!=='loans'&&<div className="bar">
      <input aria-label="Search" placeholder="Search" type="search" value={q} onChange={e=>search(e.target.value)}/>
      <select aria-label="Category" value={cat} onChange={e=>filter(e.target.value)}><option value="">All categories</option>{[...new Set((items as Item[]).map(i=>i.category))].map(c=><option key={c}>{c}</option>)}</select>
      {!has('loans')&&<input type="number" min="0" placeholder="Max price" aria-label="Max price" value={price} onChange={e=>limit(e.target.value)}/>}
      <select aria-label="Sort" value={sort} onChange={e=>order(e.target.value)}><option value="">Featured</option><option value="name">Name A–Z</option>{!has('loans')&&<option value="price">Price ↑</option>}</select>
    </div>}
    {!list.length&&<p>Nothing here yet. Try the {labels.catalog.toLowerCase()}.</p>}
    <div className="grid">{list.map(i=>{
      const name=i.name, loan=data.loans.includes(name), held=data.holds.includes(name), count=data.cart[name]||0;
      return <article key={name}>
        <div aria-hidden="true" className="art">{i.art}</div>
        <small>{i.category}</small><h3>{name}</h3><p>{i.subtitle}</p>
        {has('loans')?<p>{loan?'On loan to you':i.stock?'Available':held?'Reserved':'Checked out'}</p>:<h3>{money(i.price)} · {stock(data,i)} left</h3>}
        <div className="bar">
        {has('loans')&&(i.stock?<button onClick={()=>update(borrow(data,i),loan?'Returned':'Borrowed')}>{loan?'Return':'Borrow'}</button>:has('reservations')&&
          <button onClick={()=>update({...data,holds:toggle(data.holds,name)},held?'Reservation cancelled':'Reserved')}>{held?'Cancel reservation':'Reserve'}</button>)}
        {has('cart')&&(page==='cart'?<>
          <button aria-label="Decrease quantity" onClick={()=>update(quantity(data,i,-1),'Cart updated')}>−</button>{count}
          <button aria-label="Increase quantity" disabled={count>=stock(data,i)} onClick={()=>update(quantity(data,i,1),'Cart updated')}>+</button>
          <button className="quiet" onClick={()=>update(quantity(data,i,-count),'Removed')}>Remove</button></>:
          <button disabled={count>=stock(data,i)} onClick={()=>update(quantity(data,i,1),'Added to cart')}>Add to cart</button>)}
        {has('wishlist')&&<button className="quiet" onClick={()=>update({...data,wishes:toggle(data.wishes,name)},'Wishlist updated')}>{data.wishes.includes(name)?'Remove from wishlist':'Save to wishlist'}</button>}
        </div>
      </article>;
    })}</div>
    {page==='cart'&&list.length>0&&<article><h2>Total {money(total(data,items))}</h2>{pay?<><p>Simulated order. No money will be charged.</p>
      <button onClick={()=>{update(checkout(data,items),'Demo order placed');setPay(false)}}>Confirm demo order</button> <button className="quiet" onClick={()=>setPay(false)}>Cancel</button></>:<button onClick={()=>setPay(true)}>Checkout</button>}</article>}
    {page==='loans'&&<><h2>Borrowing history</h2>{data.history.map((v,i)=><p key={i}>{v}</p>)}</>}
  </>;
}
function Page(props:Props) {
  const {page,data,update}=props;
  if(page==='ledger'||page==='board'||page.startsWith('records-')) return <Records {...props} states={collections[Number(page.split('-')[1])]?.states} fields={page==='board'?['Task','Priority','Deadline','Status']:page==='ledger'?['Description','Type','Amount','Category','Date']:collections[Number(page.split('-')[1])].fields}/>;
  if(page==='profile') return <div className="profile"><small>Software developer</small><h1>I make complex tools feel simple.</h1><p>I build accessible interfaces and dependable web services.</p>
    <div className="grid"><article><h2>Skills</h2>TypeScript · React · Node.js · SQL</article><article><h2>Experience</h2>Product engineer · Field Studio, 2022–present</article></div>
    <h2>Projects</h2>{['Transit map','Community garden planner'].map((v,i)=><details key={v}><summary>{v}</summary><p>{i?'A shared planting calendar for neighborhood plots.':'An accessible route explorer for daily commuters.'}</p></details>)}</div>;
  if(page==='contact') return <form className="contact" onSubmit={e=>{e.preventDefault();e.currentTarget.reset();update(data,'Demo complete. No email sent.')}}>
    <p>Demo form · No email will be sent.</p><label>Name<input required pattern=".*\S.*"/></label><label>Email<input type="email" required/></label>
    <label>Message<textarea required minLength={3}/></label><button>Submit demo</button></form>;
  if(page==='dashboard') return <div className="grid">{Object.entries({
    ...(has('loans')?{'Available books':items.filter(i=>i.stock&&!data.loans.includes(i.name)).length,'My loans':data.loans.length,'Holds':data.holds.length}:{}),
    ...(has('cart')?{'Orders':data.orders.length,'Cart total':money(total(data,items))}:{}),
    ...(has('bookings')||has('events')?{'Confirmed':data.bookings.length}:{}),
    ...Object.fromEntries(model.routes.filter(r=>r.startsWith('records-')||['board','ledger'].includes(r)).map(r=>[labels[r],data.lists[r]?.length||0])),
    'Pages':model.routes.length
  }).map(([k,v])=><article key={k}><small>{k}</small><h2>{v}</h2></article>)}</div>;
  if(page==='events'||page==='bookings') {
    const events=page==='events';
    return <div className="grid">{(events?['Design workshop','Open mic night','Makers meetup']:['09:00','10:30','14:00','16:30']).map((v,i)=>{
      const key=page+v, taken=data.bookings.includes(key);
      return <article key={v}><small>{events?['Monday','Thursday','Saturday'][i]:'Next Monday'}</small><h2>{v}</h2>
        <p>{taken?'Confirmed':events?'Registration open':'Available'}</p>
        <button onClick={()=>update({...data,bookings:toggle(data.bookings,key)},taken?'Cancelled':'Confirmed')}>{taken?'Cancel':events?'Register':'Book slot'}</button></article>
    })}</div>;
  }
  return <Catalog {...props}/>;
}
export default function App() {
  const [data,setData]=useState(load);
  const [page,go]=useState(()=>{
    const route=location.hash.slice(1);
    return model.routes.includes(route)?route:model.routes[0];
  });
  useEffect(()=>{
    const route=()=>go(model.routes.includes(location.hash.slice(1))?location.hash.slice(1):model.routes[0]);
    window.addEventListener('hashchange',route);
    return ()=>window.removeEventListener('hashchange',route);
  },[]);
  const [menu,setMenu]=useState(false);
  const [message,notice]=useState('');
  const [reset,ask]=useState(false);
  function update(next:Data,text:string) {
    try {save(next);setData(next);notice(text)} catch {notice('Storage unavailable or full. Changes were not saved.')}
  }
  return <div className={'shell '+model.navigation}>
    <header><strong>{model.name}</strong><button className="menu" aria-expanded={menu} onClick={()=>setMenu(!menu)}>Menu</button>
      <nav className={menu?'open':''}>{model.routes.map(r=><button key={r} aria-current={page===r?'page':undefined} onClick={()=>{go(r);if(window.parent===window)location.hash=r;setMenu(false);notice('')}}>{labels[r]}{r==='cart'?' ('+Object.values(data.cart).reduce((a,b)=>a+b,0)+')':''}</button>)}</nav>
    </header>
    <main><small>{model.category} / {model.name}</small><h1>{labels[page]}</h1>
      <div role="status">{message}</div><Page key={page} {...{data,update,page}}/>
      <footer>Browser demo · Fictional data only. <button className="quiet" onClick={()=>ask(!reset)}>{reset?'Cancel':'Reset demo'}</button>
        {reset&&<button onClick={()=>{update(empty(),'Demo reset');ask(false)}}>Confirm reset</button>}</footer>
    </main>
  </div>;
}
