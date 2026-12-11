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

A base Kotlin/Compose, o codec JSON do protocolo de sala e a primeira camada de conexão ao broker PeerJS estão implementados. O cliente já solicita um ID, abre o WebSocket PeerJS e reconhece a abertura do broker. Os envelopes de sinalização `OFFER`, `ANSWER` e `CANDIDATE` agora têm modelos e testes unitários próprios.

**A interoperabilidade ainda não está concluída.** A próxima etapa é implementar a negociação PeerJS DataConnection sobre WebRTC, incluindo criação e resposta SDP, troca de ICE candidates, abertura do DataChannel e serialização de mensagens compatível com o Voxal original. Depois disso será possível validar entrada em salas reais; a malha de áudio WebRTC virá em seguida.

## Desenvolvimento

Abra o projeto no Android Studio. O workflow do GitHub Actions executa os testes unitários e `:app:assembleDebug` a cada push na branch `main`.

A licença de distribuição do cliente será definida antes da publicação. Consulte as licenças e atribuições de todas as dependências utilizadas.
