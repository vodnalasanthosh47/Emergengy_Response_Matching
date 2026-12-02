// ReliefLink CI pipeline: build and test everything, then the security gates.
//
//   1. Checkout
//   2. Build and test (parallel): Spring services (JaCoCo coverage), Go services (coverage),
//      client (Vitest coverage, production build)
//   3. Security scans (parallel): gosec + govulncheck (Go), npm audit (client),
//      OWASP Dependency-Check (Spring services)
//   4. SonarQube analysis of all 7 projects, each waiting for its quality gate
//   5. Docker images (needs Docker on the agent; BUILD_IMAGES)
//   6. OWASP ZAP baseline scan of the production client image (needs Docker)
//   7. Deploy to a test namespace: added with the Kubernetes manifests
//
// Jenkins setup (secops/README.md has the details): plugins Pipeline, Git, Credentials Binding,
// SonarQube Scanner; a SonarQube server named "sonarqube" and a scanner tool named
// "sonar-scanner" (Manage Jenkins → System / Tools); a Secret-text credential "nvd-api-key".
// The agent needs JDK 21, Maven, Go and Node 20 on its PATH.

pipeline {
    agent any

    parameters {
        booleanParam(name: 'DEPENDENCY_CHECK', defaultValue: true,
                description: 'OWASP Dependency-Check (slow on its first run while it downloads the NVD database)')
        booleanParam(name: 'SONAR', defaultValue: true, description: 'SonarQube analysis and quality gates')
        booleanParam(name: 'BUILD_IMAGES', defaultValue: false,
                description: 'Build the Docker images and run the ZAP scan (the agent needs Docker)')
    }

    options {
        timeout(time: 90, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '20'))
        disableConcurrentBuilds()
    }

    environment {
        SPRING_SERVICES = 'resource-service request-service matching-service notification-service'
        GO_MODULES = 'storage-coordinator-service storage-node'
        // Go tools and caches inside the workspace: the jenkins user has no Go setup of its own
        GOPATH = "${WORKSPACE}/.go"
        GOCACHE = "${WORKSPACE}/.go/cache"
        GOBIN = "${WORKSPACE}/.go/bin"
        GOSEC_VERSION = 'v2.30.0'
        GOVULNCHECK_VERSION = 'v1.10.0'
        SONAR_MAVEN = 'org.sonarsource.scanner.maven:sonar-maven-plugin:5.1.0.4751:sonar'
        IMAGE_TAG = "${env.GIT_COMMIT ? env.GIT_COMMIT.take(8) : env.BUILD_NUMBER}"
        ZAP_IMAGE = 'zaproxy/zap-stable:2.16.1'
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
                sh 'mkdir -p secops/reports'
            }
        }

        stage('Build and test') {
            parallel {
                stage('Spring services') {
                    steps {
                        sh '''
                            for s in $SPRING_SERVICES; do
                              echo "== $s"
                              (cd "$s" && mvn -B -ntp verify)
                            done
                        '''
                    }
                    post {
                        always { junit allowEmptyResults: true, testResults: '*/target/surefire-reports/*.xml' }
                    }
                }
                stage('Go services') {
                    steps {
                        sh '''
                            for m in $GO_MODULES; do
                              echo "== $m"
                              (cd "$m" && go vet ./... && go test -coverprofile=coverage.out -coverpkg=./... ./...)
                            done
                        '''
                    }
                }
                stage('Client') {
                    steps {
                        dir('client') {
                            sh 'npm ci --no-audit --no-fund'
                            sh 'npm run test:coverage'
                            sh 'npm run build'
                        }
                    }
                }
            }
        }

        stage('Security scans') {
            parallel {
                stage('gosec and govulncheck') {
                    steps {
                        sh '''
                            go install github.com/securego/gosec/v2/cmd/gosec@$GOSEC_VERSION
                            go install golang.org/x/vuln/cmd/govulncheck@$GOVULNCHECK_VERSION
                            for m in $GO_MODULES; do
                              echo "== $m"
                              cd "$m"
                              # every finding into the SonarQube report; medium and above fail the build
                              "$GOBIN/gosec" -quiet -no-fail -fmt=sonarqube -out=gosec-report.json ./...
                              "$GOBIN/gosec" -quiet -severity=medium -confidence=medium ./...
                              "$GOBIN/govulncheck" ./... | tee "../secops/reports/$m-govulncheck.txt"
                              cd ..
                            done
                        '''
                    }
                }
                stage('npm audit') {
                    steps {
                        dir('client') { sh 'npm audit --audit-level=high' }
                    }
                }
                stage('OWASP Dependency-Check') {
                    when { expression { params.DEPENDENCY_CHECK } }
                    steps {
                        withCredentials([string(credentialsId: 'nvd-api-key', variable: 'NVD_API_KEY')]) {
                            sh '''
                                for s in $SPRING_SERVICES; do
                                  echo "== $s"
                                  (cd "$s" && mvn -B -ntp org.owasp:dependency-check-maven:check)
                                done
                            '''
                        }
                    }
                    post {
                        always {
                            archiveArtifacts allowEmptyArchive: true,
                                    artifacts: '*/target/dependency-check-report.html, */target/dependency-check-report.json'
                        }
                    }
                }
            }
        }

        stage('SonarQube') {
            when { expression { params.SONAR } }
            steps {
                // sonar.qualitygate.wait: each analysis waits for its project's gate and fails the
                // build if the gate fails, so no webhook is needed and every project is checked.
                withSonarQubeEnv('sonarqube') {
                    sh '''
                        for s in $SPRING_SERVICES; do
                          (cd "$s" && mvn -B -ntp -DskipTests "$SONAR_MAVEN" -Dsonar.qualitygate.wait=true)
                        done
                    '''
                    script {
                        def scanner = tool 'sonar-scanner'
                        for (project in ['storage-coordinator-service', 'storage-node', 'client']) {
                            dir(project) { sh "${scanner}/bin/sonar-scanner -Dsonar.qualitygate.wait=true" }
                        }
                    }
                }
            }
        }

        stage('Docker images') {
            when { expression { params.BUILD_IMAGES } }
            steps {
                sh '''
                    for s in $SPRING_SERVICES $GO_MODULES client; do
                      docker build -t "relieflink-$s:$IMAGE_TAG" "$s"
                    done
                '''
            }
        }

        stage('OWASP ZAP') {
            when { expression { params.BUILD_IMAGES } }
            steps {
                // Passive baseline scan of the production client (nginx, its headers and CSP). Once the
                // test namespace exists, point it at the deployed app instead.
                sh '''
                    docker rm -f "zap-target-$BUILD_NUMBER" 2>/dev/null || true
                    docker run -d --name "zap-target-$BUILD_NUMBER" "relieflink-client:$IMAGE_TAG"
                    target_ip="$(docker inspect -f '{{.NetworkSettings.IPAddress}}' "zap-target-$BUILD_NUMBER")"
                    chmod a+w secops/reports
                    docker run --rm -v "$PWD/secops:/zap/wrk:rw" "$ZAP_IMAGE" zap-baseline.py \
                      -t "http://$target_ip:8080" -c zap-rules.tsv \
                      -r reports/zap-report.html -J reports/zap-report.json -I
                '''
            }
            post {
                always { sh 'docker rm -f "zap-target-$BUILD_NUMBER" 2>/dev/null || true' }
            }
        }
    }

    post {
        always {
            archiveArtifacts allowEmptyArchive: true, artifacts: 'secops/reports/**, */target/classes/META-INF/sbom/*.json'
        }
    }
}
