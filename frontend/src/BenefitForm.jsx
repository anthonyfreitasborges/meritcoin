import React, { useState } from 'react';

const types = {PADRAO:'Sem desconto',PERCENTUAL:'Desconto percentual',FIXO:'Desconto fixo em MC',PROGRESSIVO:'Desconto progressivo',ESPECIAL:'Benefício especial'};
export function policySummary(p) {
  if(!p || p.tipo==='PADRAO') return 'Custo padrão, sem desconto';
  if(p.tipo==='PERCENTUAL') return `${p.percentual}% de desconto`;
  if(p.tipo==='FIXO') return `${p.descontoMoedas} MC de desconto`;
  if(p.tipo==='ESPECIAL') return `${p.percentual}% de desconto a partir de ${p.minimoMoedas} MC recebidas`;
  return 'Faixas por total de MC recebidas: '+p.faixas.map(f=>`${f.minimoMoedas} MC → ${f.percentual}%`).join(' • ');
}

export default function AdvantageForm({initial,onSave,onCancel}) {
  const [form,setForm]=useState(()=>({nome:initial?.nome||'',descricao:initial?.descricao||'',fotoUrl:initial?.fotoUrl||'',custoMoedas:initial?.custoMoedas||'',
    politica:initial?.politica||{tipo:'PADRAO'}}));
  const [busy,setBusy]=useState(false); const [error,setError]=useState('');
  const set=(key,value)=>setForm(f=>({...f,[key]:value}));
  const policy=(key,value)=>setForm(f=>({...f,politica:{...f.politica,[key]:value}}));
  const p=form.politica;
  const tier=(index,key,value)=>policy('faixas',p.faixas.map((f,i)=>i===index?{...f,[key]:value}:f));
  const save=async e=>{
    e.preventDefault(); setBusy(true); setError('');
    const config={tipo:p.tipo};
    if(['PERCENTUAL','ESPECIAL'].includes(p.tipo)) config.percentual=Number(p.percentual);
    if(p.tipo==='FIXO') config.descontoMoedas=Number(p.descontoMoedas);
    if(p.tipo==='ESPECIAL') config.minimoMoedas=Number(p.minimoMoedas);
    if(p.tipo==='PROGRESSIVO') config.faixas=p.faixas.map(f=>({minimoMoedas:Number(f.minimoMoedas),percentual:Number(f.percentual)}));
    try { await onSave({...form,custoMoedas:Number(form.custoMoedas),politica:config}); if(!initial) setForm({nome:'',descricao:'',fotoUrl:'',custoMoedas:'',politica:{tipo:'PADRAO'}}); }
    catch(err) { setError(err.message); } finally { setBusy(false); }
  };
  return <section className="panel"><h2>{initial?'Editar vantagem':'Cadastrar vantagem'}</h2><p className="muted">Configure o produto e a política oferecida aos alunos.</p>
    <form className="form-grid" onSubmit={save}>
      <label>Nome da vantagem<input required maxLength={255} value={form.nome} onChange={e=>set('nome',e.target.value)}/></label>
      <label>Custo original do produto (MC)<input type="number" required min="1" max="2147483647" step="1" value={form.custoMoedas} onChange={e=>set('custoMoedas',e.target.value)}/></label>
      <label className="wide">Descrição<textarea required maxLength={2000} value={form.descricao} onChange={e=>set('descricao',e.target.value)}/></label>
      <label className="wide">URL da foto (opcional)<input type="url" maxLength={255} value={form.fotoUrl} onChange={e=>set('fotoUrl',e.target.value)} placeholder="https://..."/></label>
      <label className="wide">Política de benefício<select value={p.tipo} onChange={e=>set('politica',{tipo:e.target.value,...(e.target.value==='PROGRESSIVO'?{faixas:[{minimoMoedas:100,percentual:10}]}:{})})}>{Object.entries(types).map(([value,label])=><option key={value} value={value}>{label}</option>)}</select></label>
      {['PERCENTUAL','ESPECIAL'].includes(p.tipo)&&<label>Desconto (%)<input required type="number" min="1" max="100" step="1" value={p.percentual??''} onChange={e=>policy('percentual',e.target.value)}/></label>}
      {p.tipo==='FIXO'&&<label>Desconto em moedas (MC)<input required type="number" min="1" max={form.custoMoedas||2147483647} step="1" value={p.descontoMoedas??''} onChange={e=>policy('descontoMoedas',e.target.value)}/></label>}
      {p.tipo==='ESPECIAL'&&<label>Total mínimo de MC recebidas<input required type="number" min="1" max="9007199254740991" step="1" value={p.minimoMoedas??''} onChange={e=>policy('minimoMoedas',e.target.value)}/></label>}
      {p.tipo==='PROGRESSIVO'&&<fieldset className="wide benefit-tiers"><legend>Faixas de desconto</legend>{p.faixas.map((f,i)=><div className="benefit-tier" key={i}><label>A partir de (MC recebidas)<input required type="number" min="0" max="9007199254740991" step="1" value={f.minimoMoedas} onChange={e=>tier(i,'minimoMoedas',e.target.value)}/></label><label>Desconto (%)<input required type="number" min="1" max="100" step="1" value={f.percentual} onChange={e=>tier(i,'percentual',e.target.value)}/></label><button className="secondary-button" type="button" disabled={p.faixas.length===1} onClick={()=>policy('faixas',p.faixas.filter((_,j)=>j!==i))} aria-label={`Remover faixa ${i+1}`}>Remover</button></div>)}<button type="button" className="secondary-button" disabled={p.faixas.length>=20} onClick={()=>policy('faixas',[...p.faixas,{minimoMoedas:'',percentual:''}])}>Adicionar faixa</button><p className="form-hint">Cadastre limites e percentuais crescentes. Aplica-se a maior faixa atingida; abaixo da primeira, vale o custo original.</p></fieldset>}
      <p className="wide form-hint">Todos os descontos incidem sobre o custo em MC. O desconto percentual é arredondado para baixo em moedas inteiras. Um desconto de 100% permite resgate gratuito. O total histórico recebido não diminui ao gastar moedas. Benefícios especiais ficam bloqueados até atingir o requisito.</p>
      {error&&<div className="wide catalog-error" role="alert">{error}</div>}
      <button className="primary-button" disabled={busy}>{busy?'Salvando…':initial?'Salvar alterações':'Publicar vantagem'}</button>
      {initial&&<button type="button" disabled={busy} className="secondary-button" onClick={onCancel}>Cancelar edição</button>}
    </form>
  </section>;
}
