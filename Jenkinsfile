// ReliefLink CI/CD: check out, run every test, run the security checks, build, scan and push the
// Docker images, deploy them to Kubernetes with Ansible, then test the running deployment
// (end-to-end and k6 suites, OWASP ZAP).
//
// Jenkins credentials (Manage Jenkins → Credentials):
//   dockerhub           Username with password: humanoid2005 + a Docker Hub access token
//   sonar-token         Secret text: a SonarQube token      (only when SONAR is ticked)
//   kubeconfig          Secret file: kubeconfig for the cluster, certificates embedded
//   ansible-vault-pass  Secret file: the password of deploy/ansible/secrets.yml
pipeline {
    agent any

    options {
        skipDefaultCheckout(true) // the Checkout stage does it, so it shows in the stage view
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '10'))
        timeout(time: 90, unit: 'MINUTES')
    }

    parameters {
        booleanParam(name: 'SONAR', defaultValue: true,
                description: 'Send the code to SonarQube (localhost:9000) and fail on its quality gates')
        booleanParam(name: 'PUSH_IMAGES', defaultValue: true,
                description: 'Push the images to Docker Hub')
        booleanParam(name: 'DEPLOY', defaultValue: true,
                description: 'Deploy the pushed images to Kubernetes and test the deployment')
    }

    environment {
        // Go is a snap; its binary is used directly, as the snap launcher refuses non-login users.
        PATH = "/snap/go/current/bin:${env.PATH}"
        IMAGE_TAG = "${env.BUILD_NUMBER}"
        APP_HOST = 'relieflink.local' // app_host in deploy/ansible/group_vars/all.yml
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
                sh 'git log -1 --format="Building %h: %s (%an)"'
            }
        }

        // Every test that needs no running system: unit tests, the Go HTTP tests (tests/) and the
        // Spring Boot integration tests. Their coverage feeds SonarQube. The end-to-end and k6 tests
        // need the whole app and run after the deploy.
        stage('Test') {
            parallel {
                stage('Go') {
                    steps {
                        sh 'tests/run-tests.sh go'
                    }
                }
                // The Spring services in two lanes of two: four Maven builds at once, next to the
                // running cluster and SonarQube, push a 16 GB machine into swap.
                stage('Resource + Request Service') {
                    steps {
                        sh 'tests/run-tests.sh java resource-service request-service'
                    }
                }
                stage('Matching + Notification Service') {
                    steps {
                        sh 'tests/run-tests.sh java matching-service notification-service'
                    }
                }
                stage('Client') {
                    steps {
                        dir('client') {
                            sh 'npm ci --no-audit --no-fund'
                        }
                        sh 'tests/run-tests.sh client'
                    }
                }
            }
        }

        stage('Security scans') {
            parallel {
                stage('Go: gosec, govulncheck') {
                    steps {
                        sh 'secops/scan.sh go'
                    }
                }
                stage('Client: npm audit') {
                    steps {
                        sh 'secops/scan.sh client'
                    }
                }
            }
        }

        stage('SonarQube quality gates') {
            when { expression { params.SONAR } }
            steps {
                withCredentials([string(credentialsId: 'sonar-token', variable: 'SONAR_TOKEN')]) {
                    sh 'secops/scan.sh sonar'
                }
            }
        }

        // Four lanes, each building its images one after another. The Spring images compile
        // with Maven inside Docker, so they go two per lane, as in the Test stage.
        stage('Build images') {
            parallel {
                stage('Images: Coordinator, Storage node') {
                    steps {
                        sh 'deploy/images.sh build "$IMAGE_TAG" coordinator storage-node'
                    }
                }
                stage('Images: Resource, Request') {
                    steps {
                        sh 'deploy/images.sh build "$IMAGE_TAG" resource-service request-service'
                    }
                }
                stage('Images: Matching, Notification') {
                    steps {
                        sh 'deploy/images.sh build "$IMAGE_TAG" matching-service notification-service'
                    }
                }
                stage('Images: Client') {
                    steps {
                        sh 'deploy/images.sh build "$IMAGE_TAG" client'
                    }
                }
            }
        }

        stage('Scan images (Trivy)') {
            steps {
                sh 'deploy/images.sh scan "$IMAGE_TAG"'
            }
        }

        stage('Push images') {
            when { expression { params.PUSH_IMAGES } }
            steps {
                withCredentials([usernamePassword(credentialsId: 'dockerhub',
                        usernameVariable: 'DOCKER_USER', passwordVariable: 'DOCKER_TOKEN')]) {
                    sh '''
                        echo "$DOCKER_TOKEN" | docker login -u "$DOCKER_USER" --password-stdin
                        deploy/images.sh push "$IMAGE_TAG"
                    '''
                }
            }
            post {
                always {
                    sh 'docker logout'
                }
            }
        }

        // The cluster pulls this build's images from Docker Hub, so deploying needs the push.
        stage('Deploy to Kubernetes (Ansible)') {
            when { expression { params.PUSH_IMAGES && params.DEPLOY } }
            steps {
                withCredentials([file(credentialsId: 'kubeconfig', variable: 'KUBECONFIG'),
                                 file(credentialsId: 'ansible-vault-pass', variable: 'ANSIBLE_VAULT_PASSWORD_FILE')]) {
                    dir('deploy/ansible') {
                        sh 'ansible-playbook deploy.yml -e image_tag="$IMAGE_TAG"'
                    }
                }
            }
        }

        stage('Test the deployment (e2e, k6)') {
            when { expression { params.PUSH_IMAGES && params.DEPLOY } }
            steps {
                withCredentials([file(credentialsId: 'kubeconfig', variable: 'KUBECONFIG')]) {
                    sh 'tests/run-cluster-tests.sh'
                }
            }
        }

        // ZAP runs on minikube's Docker network and reaches the app through the ingress, as a
        // browser would; the node's address comes from the kubeconfig.
        stage('OWASP ZAP scan') {
            when { expression { params.PUSH_IMAGES && params.DEPLOY } }
            steps {
                withCredentials([file(credentialsId: 'kubeconfig', variable: 'KUBECONFIG')]) {
                    sh '''
                        NODE_IP=$(kubectl config view --minify -o jsonpath='{.clusters[0].cluster.server}' | sed 's#.*//##; s#:.*##')
                        ZAP_TARGET="http://$APP_HOST" \
                        ZAP_DOCKER_ARGS="--network minikube --add-host $APP_HOST:$NODE_IP" \
                            secops/scan.sh zap
                    '''
                }
            }
        }
    }

    post {
        always {
            junit allowEmptyResults: true, testResults: '*/target/surefire-reports/*.xml'
            archiveArtifacts allowEmptyArchive: true, artifacts: 'secops/reports/**'
            sh 'deploy/images.sh clean "$IMAGE_TAG" || true'
        }
    }
}
