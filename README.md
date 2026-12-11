# AI Agents Installations

Pacotes de agentes de desenvolvimento reutilizáveis para Codex, GitHub Copilot e Claude Code, com instalação global ou por projeto e skills compartilhadas.

## Estrutura

| Pasta | Finalidade |
| --- | --- |
| [agents-codex](agents-codex/) | Agentes TOML do Codex e integração com o seletor do VS Code |
| [agents-copilot](agents-copilot/) | Agentes Markdown para o harness Copilot e Copilot CLI |
| [agents-claude](agents-claude/) | Subagentes Markdown nativos do Claude Code |
| [skills](skills/) | Skills portáveis, independentes do provedor |

## Instalação

Clone ou extraia este repositório em uma pasta separada. Copie os arquivos internos do pacote escolhido, não a pasta do pacote inteira, para os destinos abaixo. `~` significa a pasta pessoal (no Windows, normalmente `%USERPROFILE%`). Mescle diretórios existentes; não sobrescreva configurações pessoais ou credenciais. Escolha instalação global **ou** por projeto para evitar agentes duplicados.

| Harness | Origem | Global | Por projeto |
| --- | --- | --- | --- |
| Codex | agents-codex/.codex/agents/ | ~/.codex/agents/ (ou CODEX_HOME/agents/) | .codex/agents/ |
| Copilot | agents-copilot/.github/agents/ | ~/.copilot/agents/ | .github/agents/ |
| Claude Code | agents-claude/.claude/agents/ | ~/.claude/agents/ | .claude/agents/ |

### Codex — aplicativo, CLI e IDE

Copie os TOML conforme a tabela. Mescle as opções necessárias de `agents-codex/.codex/config.toml` na configuração do escopo escolhido; não substitua o arquivo inteiro. Abra nova sessão local no aplicativo ChatGPT/Codex, CLI ou extensão oficial do Codex. Peça que a sessão principal leia `orquestrador.toml` instalado e siga suas instruções, usando os subagentes nativos. No VS Code Agents Window, para exibir o seletor, copie também `agents-codex/.github/agents/` para o projeto, ou use as instruções globais do [pacote Codex](agents-codex/README.md). Selecione o harness Codex, não Copilot. Sessões remotas não herdam automaticamente os arquivos pessoais da máquina.

### GitHub Copilot — CLI e IDE

Instale os arquivos `*.agent.md` conforme a tabela. No terminal, execute `copilot`, selecione `/agent` e escolha `orquestrador`, ou use `copilot --agent orquestrador --prompt "Descreva a tarefa"`. No VS Code, abra Agents Window ou Chat, selecione o harness Copilot e o agente `orquestrador`. Em outras IDEs (JetBrains, Visual Studio etc.), use o seletor de custom agents se a versão instalada oferecer suporte; caso contrário, execute Copilot CLI no terminal da IDE. Confira modelos e ferramentas efetivamente disponíveis antes de usar. O Copilot no site GitHub e sessões cloud exigem configuração no repositório/ambiente remoto.

### Claude Code — aplicativo, CLI e IDE

Instale os arquivos Markdown em `.claude/agents/` ou `~/.claude/agents/`. No terminal do projeto execute `claude --agent orquestrador`. No Claude Desktop, use a aba Code com uma sessão local do projeto; peça o uso do orquestrador instalado ou selecione-o quando disponível. Na extensão Claude Code para VS Code ou integração de IDE compatível, abra o projeto e solicite explicitamente o agente; se o cliente não oferecer seleção de agente principal, execute o comando no terminal integrado. Use `/agents` no CLI para conferir descoberta. O chat convencional do Claude não equivale a Claude Code.

### Skills compartilhadas

Copie a pasta inteira de cada skill desejada (incluindo SKILL.md, scripts e referências). Para [economical-testing](skills/economical-testing/), os destinos são:

| Harness | Global | Projeto |
| --- | --- | --- |
| Codex | ~/.agents/skills/economical-testing/ | .agents/skills/economical-testing/ |
| Copilot | ~/.copilot/skills/economical-testing/ | .github/skills/economical-testing/ |
| Claude Code | ~/.claude/skills/economical-testing/ | .claude/skills/economical-testing/ |

Abra nova sessão e confirme descoberta. O runner opcional exige PowerShell 7. Não precisa copiar scripts para cada projeto.

## Fluxo e economia

AUTO escolhe ECO (LOW: execução direta ou implementação pontual), BALANCED (MEDIUM: implementação e revisão), DEEP (HIGH/CRITICAL: planejamento, implementação, revisão e arbitragem sob demanda). Gates, critérios de aceite e autorizações Git permanecem obrigatórios. Modelos econômicos são preferidos quando adequados; modelos avançados são reservados para riscos maiores. Claude usa aliases haiku, sonnet e opus; Codex e Copilot possuem perfis próprios. Preços, descontos, IDs e disponibilidade variam: confirme na interface; não há garantia de economia medida.

## Validação após instalar

1. Abra nova sessão e confira agentes e skills.
2. Peça uma tarefa LOW descartável e confirme que não há delegações desnecessárias.
3. Peça uma tarefa MEDIUM/HIGH e confira papéis, modelos, evidências e limites.
4. Confira que nenhum commit, push, PR ou merge ocorre sem autorização.
5. Compare consumo em tarefas equivalentes; revise configurações se o cliente ignorar campos.

## Documentação oficial

- [Codex: subagentes](https://learn.chatgpt.com/docs/agent-configuration/subagents)
- [Codex: configuração](https://learn.chatgpt.com/docs/config-file/config-basic)
- [Copilot CLI: custom agents](https://docs.github.com/en/copilot/how-tos/copilot-cli/customize-copilot/create-custom-agents-for-cli)
- [Claude Code: subagentes](https://code.claude.com/docs/en/sub-agents)
- [VS Code: custom agents](https://code.visualstudio.com/docs/agent-customization/custom-agents)
- [VS Code: skill locations](https://code.visualstudio.com/docs/agents/reference/agent-skills-reference)

Templates de instruções não são garantias determinísticas de execução. Permissões, suporte a ferramentas e modelos dependem do cliente, conta e versão.


## Integração opcional com n8n

[AI Agents — Context Platform](integrations/n8n/README.md): MCP centralizado, PostgreSQL/pgvector, Redis, memória técnica, documentação, recuperação de contexto, compactação de logs e evidências de teste. GitHub, GitLab, CI/CD e Grafana/Loki são opt-in. Instale as skills [project-context](skills/project-context/) e [technical-memory](skills/technical-memory/) se utilizar a integração. Os agentes continuam funcionando sem n8n.
