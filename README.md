# Komikku Teldrive Extensions

Komikku용 Teldrive 확장 소스 저장소입니다.

이 저장소는 Teldrive 확장 소스 코드와 확장 메타데이터만 관리합니다. Komikku 빌드 환경, Gradle 빌드 로직 및 APK 패키징은 별도 빌드 저장소에 위탁합니다.

## 제공 확장

- **Teldrive** — Teldrive 서버의 폴더와 미디어 파일을 Komikku에서 탐색합니다.

## 구조

- `src/all/teldrive/` — Komikku Teldrive 확장 모듈
- `.github/workflows/` — 외부 Komikku 빌드 파이프라인 호출 및 결과 수집
- `repo/` — 빌드 시스템이 생성하여 배포하는 확장 카탈로그 (별도 브랜치)

이 저장소에서는 로컬 Gradle 빌드 설정이나 Komikku 본체 소스를 관리하지 않습니다.
