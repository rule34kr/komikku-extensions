# Komikku Teldrive Extension

Komikku에서 Teldrive 서버의 폴더와 미디어 파일을 탐색하기 위한 확장 소스 저장소입니다.

## 저장소 역할

- `src/all/teldrive/`: Teldrive 확장 소스만 관리합니다.
- 빌드 환경: [yuzono/tachiyomi-extensions](https://github.com/yuzono/tachiyomi-extensions)의 Keiyoushi 기반 Gradle 빌드 시스템을 사용합니다.
- 앱: [Komikku](https://github.com/komikku-app/komikku)는 확장을 설치해 사용하는 뷰어 앱입니다.

## 빌드 및 배포 흐름

1. `main` 브랜치에 Teldrive 모듈 변경을 push합니다.
2. GitHub Actions가 Yuzono 확장 저장소를 빌드 환경으로 가져옵니다.
3. 이 저장소의 `src/all/teldrive/`만 빌드 환경에 덮어씁니다.
4. 서명된 APK와 확장 JAR을 빌드하고 lint를 검사합니다.
5. 성공하면 `repo` 브랜치에 APK, JAR 및 확장 카탈로그(`index.json`, `index.pb`)를 게시합니다.

빌드 워크플로는 `main` 브랜치의 Teldrive 모듈 변경 push로만 실행됩니다. Pull request 및 수동 실행 트리거는 사용하지 않습니다.

## 확장 저장소 주소

카탈로그 게시가 완료되면 Komikku에 다음 주소를 추가할 수 있습니다.

```
https://raw.githubusercontent.com/rule34kr/komikku-extensions/repo/index.pb
```
