import React, { useState } from 'react';
import { GraduationCap, Plus } from 'lucide-react';

export default function SemesterManager({ semesters, teacherCount, onStart, onFinish }) {
  const active = semesters.find(semester => semester.ativo);
  const now = new Date();
  const [year, setYear] = useState(now.getFullYear());
  const [period, setPeriod] = useState('1');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const description = `${year}/${period}`;
  const repeated = semesters.some(semester => semester.descricao.toLowerCase() === description.toLowerCase());

  async function run(action) {
    setBusy(true); setError('');
    try { await action(); }
    catch (cause) { setError(cause.message); }
    finally { setBusy(false); }
  }

  return <section className="panel semester-manager">
    <h2>Gestão de semestres</h2>
    {active ? <>
      <div className="semester-current">
        <GraduationCap size={23}/>
        <div><strong>Semestre {active.descricao} em andamento</strong>
          <span>Iniciado em {new Date(active.inicio).toLocaleString('pt-BR')}</span>
          <span>{active.professoresCreditados} professor(es) receberam 1.000 MC nesta abertura.</span>
        </div>
      </div>
      <p className="muted">Para abrir outro semestre, encerre este primeiro. O encerramento preserva saldos, extratos e créditos já distribuídos.</p>
      <button className="secondary-button" disabled={busy} onClick={() => {
        if (window.confirm(`Encerrar o semestre ${active.descricao}? Os créditos já distribuídos serão mantidos.`)) run(onFinish);
      }}>{busy ? 'Aguarde…' : `Encerrar ${active.descricao}`}</button>
    </> : <>
      <p className="muted">Escolha o ano e o período. Ao iniciar, cada professor já cadastrado recebe 1.000 MC uma vez neste semestre.</p>
      <form className="semester-form" onSubmit={event => {event.preventDefault(); run(() => onStart(description));}}>
        <label>Ano letivo<input type="number" min="2000" max="2100" step="1" required value={year} onChange={event => setYear(event.target.value)}/></label>
        <label>Período<select value={period} onChange={event => setPeriod(event.target.value)}><option value="1">1º semestre</option><option value="2">2º semestre</option></select></label>
        <button className="primary-button" disabled={busy || repeated || !year || Number(year)<2000 || Number(year)>2100}>
          <Plus size={16}/>{busy ? 'Iniciando…' : `Iniciar ${description}`}
        </button>
      </form>
      <p className="form-hint">Professores que receberão o crédito agora: <b>{teacherCount}</b>. Alunos, empresas e professores cadastrados depois não recebem este crédito retroativamente.</p>
      {repeated && <p className="catalog-error">O semestre {description} já consta no histórico. Selecione outro ano ou período.</p>}
    </>}
    {error && <p className="catalog-error" role="alert">{error}</p>}
  </section>;
}
