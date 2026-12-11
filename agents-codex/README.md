# Codex

Pacote único para instalação global ou por projeto. Veja [guia principal](../README.md).

Copie `.codex/agents/*.toml` para `~/.codex/agents/` (ou CODEX_HOME/agents/) ou para `.codex/agents/` do projeto. Mescle `.codex/config.toml` com a configuração existente, mantendo as chaves de nível superior e a tabela [agents] sem duplicatas. Os TOML definem os modelos e esforços; o modelo principal econômico configurado é gpt-6-luna/low, sujeito à disponibilidade.

No aplicativo/CLI/extensão Codex, abra sessão local e peça que a sessão principal leia o arquivo orquestrador.toml instalado e siga developer_instructions, usando os papéis nativos. No VS Code Agents Window, selecione Codex e copie `.github/agents/` do pacote para o projeto. Para instalação global do seletor, copie os Markdown para `~/.codex/vscode-agents/` e registre esse diretório nas configurações de custom agents se a versão do editor suportar `chat.agentFilesLocations`. O wrapper de projeto aponta para .codex/agents/orquestrador.toml; para uso global utilize o wrapper específico fornecido em vscode-agents-global ou informe o caminho absoluto no prompt. Não instale ambos os wrappers no mesmo escopo.

O fluxo usa ECO/BALANCED/DEEP, testes econômicos e autorização explícita de operações Git. Preserve a confiança do projeto, permissões e gates. Confirme descoberta, modelo efetivo e execução de testes antes de publicar.
