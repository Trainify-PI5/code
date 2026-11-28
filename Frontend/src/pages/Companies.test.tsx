import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, expect, it, vi } from 'vitest';
import { MemoryRouter } from 'react-router-dom';
import Companies from './Companies';
import CompanyRegistration from '../components/CompanyRegistration';
import { ToastProvider } from '../components/ui';
import api from '../services/api';
import { useAuthStore } from '../store/authStore';

vi.mock('../services/api', () => ({ default: { get: vi.fn(), post: vi.fn(), delete: vi.fn() } }));
beforeEach(() => {
  vi.clearAllMocks();
  useAuthStore.setState({ user: { id: 'root', name: 'Admin', email: 'root@example.com', department: '', role: 'SUPER_ADMIN', tenantId: 'novatech' } });
  vi.mocked(api.get).mockResolvedValue({ data: [] });
});
const show = () => render(<MemoryRouter><ToastProvider><CompanyRegistration prefill={{ companyName: 'Cliente', adminName: 'Ana', adminEmail: 'ana@example.com' }} onClose={() => {}} /></ToastProvider></MemoryRouter>);

it('usa os dados comerciais apenas como preenchimento e cria a empresa após enviar o formulário', async () => {
  vi.mocked(api.post).mockResolvedValue({ data: { id: 'company-1', name: 'Cliente', invitationToken: 'a'.repeat(64) } });
  show();
  expect(screen.getByLabelText('Nome da empresa')).toHaveValue('Cliente');
  expect(api.post).not.toHaveBeenCalled();
  const button = screen.getByRole('button', { name: 'Criar empresa e gerar convite' });
  await waitFor(() => expect(button).toBeEnabled());
  await userEvent.click(button);
  expect(await screen.findByText('Empresa criada. Copie o convite do administrador abaixo.')).toBeInTheDocument();
  expect(api.post).toHaveBeenCalledWith('/tenants?delivery=LINK', expect.objectContaining({ name: 'Cliente', adminName: 'Ana', adminEmail: 'ana@example.com', requestId: expect.any(String) }));
  expect(screen.getByRole('link', { name: 'Ver empresa' })).toHaveAttribute('href', '/companies?company=company-1');
});

it('preserva o formulário e o identificador ao tentar novamente após uma falha', async () => {
  vi.mocked(api.post).mockRejectedValue(new Error('offline'));
  show();
  const button = screen.getByRole('button', { name: 'Criar empresa e gerar convite' });
  await waitFor(() => expect(button).toBeEnabled());
  await userEvent.click(button);
  await screen.findByText('Não foi possível concluir a criação. Tente novamente. Se o problema continuar, contate o suporte.');
  expect(screen.getByLabelText('E-mail do administrador')).toHaveValue('ana@example.com');
  await userEvent.click(button);
  expect(api.post).toHaveBeenCalledTimes(2);
  expect(vi.mocked(api.post).mock.calls[0][1]).toEqual(vi.mocked(api.post).mock.calls[1][1]);
});

it('mostra empresas cadastradas e abre cadastro somente pela ação Nova empresa', async () => {
  vi.mocked(api.get).mockResolvedValue({ data: [{ id: 'company-1', name: 'Cliente existente' }] });
  render(<MemoryRouter><ToastProvider><Companies /></ToastProvider></MemoryRouter>);
  expect(await screen.findByRole('heading', { name: 'Cliente existente' })).toBeInTheDocument();
  expect(screen.queryByLabelText('Nome da empresa')).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: 'Nova empresa' }));
  expect(screen.getByRole('dialog', { name: 'Cadastrar empresa' })).toBeInTheDocument();
  expect(screen.getByLabelText('Nome da empresa')).toHaveValue('');
  expect(api.post).not.toHaveBeenCalled();
});

it('exige o nome antes de excluir e protege a empresa da sessão', async () => {
  vi.mocked(api.get).mockResolvedValue({ data: [{ id: 'novatech', name: 'NovaTech' }, { id: 'test', name: 'TestB' }] });
  vi.mocked(api.delete).mockResolvedValue({});
  render(<MemoryRouter><ToastProvider><Companies /></ToastProvider></MemoryRouter>);
  await userEvent.click(await screen.findByRole('button', { name: 'Excluir empresa TestB' }));
  expect(screen.queryByRole('button', { name: 'Excluir empresa NovaTech' })).not.toBeInTheDocument();
  const confirm = screen.getByRole('button', { name: 'Excluir definitivamente' });
  expect(confirm).toBeDisabled();
  await userEvent.type(screen.getByLabelText('Digite o nome completo da empresa'), 'TestB');
  await userEvent.click(confirm);
  await waitFor(() => expect(screen.queryByRole('heading', { name: 'TestB' })).not.toBeInTheDocument());
  expect(api.delete).toHaveBeenCalledWith('/tenants/test', { data: { confirmationName: 'TestB' } });
  expect(screen.getByRole('heading', { name: 'NovaTech' })).toBeInTheDocument();
});

it('mantém a empresa e informa o erro quando a exclusão falha', async () => {
  vi.mocked(api.get).mockResolvedValue({ data: [{ id: 'test', name: 'TestB' }] });
  vi.mocked(api.delete).mockRejectedValue({ response: { data: { detail: 'Empresa protegida.' } } });
  render(<MemoryRouter><ToastProvider><Companies /></ToastProvider></MemoryRouter>);
  await userEvent.click(await screen.findByRole('button', { name: 'Excluir empresa TestB' }));
  await userEvent.type(screen.getByLabelText('Digite o nome completo da empresa'), 'TestB');
  await userEvent.click(screen.getByRole('button', { name: 'Excluir definitivamente' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Empresa protegida.');
  expect(screen.getByRole('heading', { name: 'TestB' })).toBeInTheDocument();
});
