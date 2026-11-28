import { useCallback, useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Building2, Plus, Trash2, Mail, ArrowRight } from 'lucide-react';
import api from '../services/api';
import { PageContainer, PageHeader, Button, Input, Modal, useToast } from '../components/ui';
import { useAuthStore } from '../store/authStore';
import CompanyInvitations from '../components/CompanyInvitations';
import CompanyRegistration, { type Company } from '../components/CompanyRegistration';
import FieldError from '../components/ui/FieldError';

export default function Companies() {
  const actor = useAuthStore(state => state.user);
  const toast = useToast();
  const [deleting, setDeleting] = useState<Company | null>(null);
  const [confirmation, setConfirmation] = useState('');
  const [deleteError, setDeleteError] = useState('');
  const [busy, setBusy] = useState(false);
  const [params, setParams] = useSearchParams();
  const selected = params.get('company') || '';
  const [companies, setCompanies] = useState<Company[]>([]);
  const [search, setSearch] = useState('');
  const [registering, setRegistering] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  useEffect(() => {
    let active = true;
    setLoading(true);
    setError('');
    api.get<Company[]>('/tenants').then(({ data }) => { if (active) setCompanies(data); })
      .catch(() => { if (active) setError('Não foi possível carregar as empresas.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [reload]);
  const company = companies.find(item => item.id === selected);
  const visible = companies.filter(item => item.name.toLocaleLowerCase().includes(search.trim().toLocaleLowerCase()));
  const closeDeletion = useCallback(() => {
    if (busy) return;
    setDeleting(null);
    setConfirmation('');
    setDeleteError('');
  }, [busy]);
  const deleteCompany = async () => {
    if (!deleting || busy || confirmation.trim() !== deleting.name) return;
    setBusy(true);
    setDeleteError('');
    try {
      await api.delete('/tenants/' + deleting.id, { data: { confirmationName: confirmation.trim() } });
      setCompanies(current => current.filter(item => item.id !== deleting.id));
      if (selected === deleting.id) setParams({});
      setDeleting(null);
      setConfirmation('');
      toast.success('Empresa excluída.');
    } catch (error: unknown) {
      const response = (error as { response?: { data?: { detail?: string } } }).response;
      setDeleteError(response?.data?.detail || 'Não foi possível excluir a empresa. Atualize a lista para conferir a situação e tente novamente.');
    } finally {
      setBusy(false);
    }
  };

  return <PageContainer className="pb-12">
    <PageHeader icon={<Building2 className="h-6 w-6" />} title="Empresas clientes" subtitle="Consulte as empresas cadastradas e gerencie seus convites."
      actions={<Button onClick={() => setRegistering(true)}><Plus className="h-4 w-4" />Nova empresa</Button>} />
    <div className="mb-6 flex items-end gap-4">
      <Input wrapperClassName="flex-1" label="Buscar empresa" value={search} onChange={event => setSearch(event.target.value)} />
      <Button variant="ghost" disabled={loading} onClick={() => setReload(value => value + 1)}>Atualizar</Button>
    </div>
    {loading ? <p role="status">Carregando empresas...</p> : error ? <FieldError>{error}</FieldError> : <>
      <div className="grid gap-4 sm:grid-cols-2">
        {visible.map(item => <article key={item.id} className="rounded-xl border border-outline-variant bg-surface-container-lowest p-5">
          <h2 className="text-lg font-semibold break-words">{item.name}</h2>
          <div className="mt-4 flex flex-wrap items-center gap-3 border-t border-outline-variant pt-4">
          <Button onClick={() => setParams({ company: item.id })} aria-label={'Gerenciar convites de ' + item.name}
            aria-pressed={selected === item.id}
            className="min-h-11 w-full gap-3 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-surface-container-lowest sm:w-auto">
            <Mail className="h-4 w-4" aria-hidden="true" />
            Gerenciar convites
            <ArrowRight className="h-4 w-4" aria-hidden="true" />
          </Button>
          {actor?.role === 'SUPER_ADMIN' && item.id !== actor.tenantId && (
            <Button variant="danger" className="min-h-11 w-full sm:w-auto" aria-label={'Excluir empresa ' + item.name} onClick={() => { setDeleting(item); setConfirmation(''); setDeleteError(''); }}>
              <Trash2 className="h-4 w-4" aria-hidden="true" />Excluir empresa
            </Button>
          )}
          </div>
        </article>)}
      </div>
      {!visible.length && <p className="text-on-surface-variant">{companies.length ? 'Nenhuma empresa encontrada.' : 'Nenhuma empresa cadastrada.'}</p>}
      {company && <section className="mt-8 space-y-5" aria-label={'Gestão de ' + company.name}>
        <div className="flex items-center justify-between gap-3"><h2 className="text-xl font-bold">Convites de {company.name}</h2><Button variant="ghost" onClick={() => setParams({})}>Fechar gestão</Button></div>
        <CompanyInvitations key={company.id} tenantId={company.id} />
      </section>}
      {selected && !company && <p role="alert" className="mt-6">A empresa selecionada não está disponível.</p>}
    </>}
    {registering && <CompanyRegistration onClose={() => setRegistering(false)} onCreated={created => setCompanies(current => [...current.filter(item => item.id !== created.id), created])} />}
    <Modal open={!!deleting} onClose={closeDeletion} title="Excluir empresa"
      footer={<><Button variant="ghost" disabled={busy} onClick={closeDeletion}>Cancelar</Button>
        <Button variant="danger" disabled={busy || confirmation.trim() !== deleting?.name} onClick={deleteCompany}>{busy ? 'Excluindo...' : 'Excluir definitivamente'}</Button></>}>
      <p className="mb-4 text-sm text-on-surface-variant">
        A exclusão de <strong>{deleting?.name}</strong> é permanente. Serão removidos todos os seus usuários, incluindo administradores e superadministradores, além de convites, cursos, matrículas, avaliações, certificados, fóruns e históricos.
      </p>
      <Input label="Digite o nome completo da empresa" value={confirmation} disabled={busy} onChange={event => setConfirmation(event.target.value)} autoComplete="off" />
      {deleteError && <FieldError>{deleteError}</FieldError>}
    </Modal>
  </PageContainer>;
}
