# Voxal-Android

Cliente Android nativo do [Voxal](https://github.com/ErwannRobin/Voxal), desenvolvido em Kotlin e Jetpack Compose.

## Objetivo

Criar uma implementação Android nativa, sem navegador, WebView ou camada Capacitor, mantendo interoperabilidade com as salas e os participantes do Voxal original.

## Base técnica

- Kotlin + Jetpack Compose + Material 3
- Android nativo (sem Flutter, Java de aplicação ou layouts XML)
- WebRTC nativo para áudio P2P
- Cliente de sinalização compatível com PeerJS 1.5.4
- Protocolo de sala compatível com Voxal protocol v5
- Identificador: `com.breno2840.voxal`

## Protocolo e topologia

- Sinalização em estrela: anfitrião ↔ participantes por PeerJS DataConnection.
- Áudio em malha completa: participante ↔ participante por WebRTC MediaConnection.
- Áudio não é encaminhado por SFU.
- Migração do anfitrião segue a cadeia autoritativa `successorIds` / `deputyId`.
- Heartbeat do anfitrião: 2 segundos; timeout: 7 segundos.
- Mensagens desconhecidas e campos futuros devem ser tolerados.

Referências:
- [Código-fonte original](https://github.com/ErwannRobin/Voxal)
- [Arquitetura e protocolo](https://github.com/ErwannRobin/Voxal/blob/main/src/main.js)
- [Migração de anfitrião](https://github.com/ErwannRobin/Voxal/blob/main/docs/host-migration.md)

## Estado atual

A base Kotlin/Compose, o codec JSON do protocolo de sala e a conexão ao broker PeerJS estão implementados. O cliente solicita um ID, abre o WebSocket PeerJS e processa mensagens do broker. A primeira implementação da negociação PeerJS DataConnection também foi adicionada: cria DataChannels WebRTC confiáveis, troca SDP/ICE pelo broker e usa JSON para que o cliente original aceite a conexão.

**A interoperabilidade ainda não está concluída.** Nesta etapa, a conexão de saída anuncia `serialization: "json"`, compatível com o PeerJS original. A recepção de conexões iniciadas pelo Voxal original ainda precisa do decodificador BinaryPack, pois o `peer.connect()` atual do original usa a serialização binária padrão. Também falta integrar a camada de conexão ao fluxo de sala da interface, validar ICE/TURN em redes reais e implementar a malha de áudio WebRTC. Os testes unitários e a compilação verificam a estrutura do protocolo, mas não substituem o teste entre dois dispositivos.

## Desenvolvimento

Abra o projeto no Android Studio. O workflow do GitHub Actions executa os testes unitários e `:app:assembleDebug` a cada push na branch `main`.

A licença de distribuição do cliente será definida antes da publicação. Consulte as licenças e atribuições de todas as dependências utilizadas.
