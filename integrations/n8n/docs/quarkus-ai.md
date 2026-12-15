# IA declarativa no Quarkus

A alternativa integrada ao ecossistema Quarkus para vários casos atendidos por Spring AI é **Quarkus LangChain4j**. A documentação oficial descreve serviços CDI declarativos com `@RegisterAiService`, modelos de embeddings, recuperação RAG e provedores como Ollama e OpenAI.

## Aplicação neste serviço

| Parte atual | Avaliação |
| --- | --- |
| HTTP manual para `/api/embed` em `Adapters.vector` | Um `EmbeddingModel` injetável pode reduzir serialização, chamada HTTP e leitura da resposta. |
| Futuras respostas geradas por LLM | Interfaces `@RegisterAiService` podem encapsular prompts, ferramentas e recuperação. O serviço atual não gera respostas via LLM. |
| Chamadas administrativas ao n8n | Use cliente REST tipado do Quarkus se for refatorar; LangChain4j não substitui a API administrativa. |
| Autorização por projeto/revisão, evidências e ranking híbrido | Preserve as regras da aplicação e o schema. Trocar por um embedding store genérico exige validar filtros, transações e compatibilidade dos dados. |
| Sanitização de dados | Mantenha a barreira determinística antes de qualquer modelo. Um serviço de chat/moderação não equivale a um detector completo de dados pessoais. |

Recomendação: começar isolando embeddings atrás de uma interface da aplicação, manter o hash lexical sem dependência de provedor como opção e avaliar LangChain4j somente para o adaptador Ollama. Antes de adotar, valide a versão compatível com Quarkus 4.0.2, contrato de vetores, timeouts, falhas, consumo de memória e inicialização. Não habilite chat memory, ingestão automática, ferramentas ou chamadas pagas por padrão.

A sanitização implementada neste PR não depende de LangChain4j e não altera o provedor ou o modelo de embeddings. Nenhuma dependência nova de IA foi adicionada.

## Fontes oficiais

- [Quarkus LangChain4j](https://docs.quarkiverse.io/quarkus-langchain4j/dev/index.html)
- [AI Services e EmbeddingModel](https://docs.quarkiverse.io/quarkus-langchain4j/dev/ai-services.html)
- [Integração Quarkus no LangChain4j](https://docs.langchain4j.dev/integrations/frameworks/quarkus/)

As páginas `dev` descrevem o desenvolvimento atual; os exemplos e versões devem ser conferidos na documentação da versão escolhida antes da migração.
