pipeline {
    agent any

    parameters {
        choice(
            name: 'ENVIRONMENT',
            choices: ['dev', 'test'],
            description: 'Выберите окружение для развертывания и запуска (dev или test)'
        )
    }

    environment {
        DEPLOY_DIR = 'C:\\JenkinsDeploy\\MusicService'
    }

    stages {
        stage('Validate Environment') {
            steps {
                script {
                    if (!(params.ENVIRONMENT in ['dev', 'test'])) {
                        error("Неподдерживаемое окружение '${params.ENVIRONMENT}'. Допустимы только: dev, test.")
                    }
                    echo "Выбрано окружение развертывания: ${params.ENVIRONMENT}"
                }
            }
        }

        stage('Build') {
            steps {
                bat 'mvn -B -ntp clean compile'
            }
        }

        stage('Static Analysis') {
            steps {
                bat 'mvn -B -ntp checkstyle:check'
            }
        }

        stage('Test') {
            steps {
                bat encoding: 'UTF-8', script: 'mvn -B -ntp test -Dtest=!ReliabilityPlaylistServiceTest,!ConfigurationTest,!PlaylistServiceConfigTest'
            }
        }

        stage('Reliability Testing') {
            steps {
                echo 'Running reliability, boundary and failure-simulation tests...'
                bat encoding: 'UTF-8', script: 'mvn -B -ntp test -Dtest=ReliabilityPlaylistServiceTest,ConfigurationTest,PlaylistServiceConfigTest'
            }
        }

        stage('Package') {
            steps {
                bat 'mvn -B -ntp package -DskipTests'
                archiveArtifacts artifacts: 'target/music-service-1.0-SNAPSHOT.jar'
            }
        }

        stage('Deploy') {
            steps {
                bat '''
                    if not exist "target\\music-service-1.0-SNAPSHOT.jar" (
                        echo [DEPLOY ERROR] JAR artifact not found in target\\
                        exit /b 1
                    )
                    if not exist "config\\dev.properties" (
                        echo [DEPLOY ERROR] Missing config\\dev.properties
                        exit /b 1
                    )
                    if not exist "config\\test.properties" (
                        echo [DEPLOY ERROR] Missing config\\test.properties
                        exit /b 1
                    )

                    if not exist "%DEPLOY_DIR%" mkdir "%DEPLOY_DIR%"
                    if not exist "%DEPLOY_DIR%\\config" mkdir "%DEPLOY_DIR%\\config"
                    if not exist "%DEPLOY_DIR%\\backup" mkdir "%DEPLOY_DIR%\\backup"

                    if exist "%DEPLOY_DIR%\\music-service-1.0-SNAPSHOT.jar" (
                        echo [BACKUP] Saving previous JAR to %DEPLOY_DIR%\\backup\\previous-music-service.jar
                        copy /Y "%DEPLOY_DIR%\\music-service-1.0-SNAPSHOT.jar" "%DEPLOY_DIR%\\backup\\previous-music-service.jar"
                        if errorlevel 1 (
                            echo [DEPLOY ERROR] Failed to create backup of previous JAR!
                            exit /b 1
                        )
                    ) else (
                        echo [BACKUP] Previous JAR does not exist yet - first deployment.
                    )

                    echo [DEPLOY] Copying new JAR and configuration files to %DEPLOY_DIR%
                    copy /Y "target\\music-service-1.0-SNAPSHOT.jar" "%DEPLOY_DIR%\\music-service-1.0-SNAPSHOT.jar"
                    if errorlevel 1 exit /b 1
                    copy /Y "config\\dev.properties" "%DEPLOY_DIR%\\config\\dev.properties"
                    if errorlevel 1 exit /b 1
                    copy /Y "config\\test.properties" "%DEPLOY_DIR%\\config\\test.properties"
                    if errorlevel 1 exit /b 1
                    echo [DEPLOY] Deployment completed successfully.
                '''
            }
        }

        stage('Run and Verify') {
            steps {
                withCredentials([string(credentialsId: 'music-service-account-secret', variable: 'ACCOUNT_SECRET_TOKEN')]) {
                    bat encoding: 'UTF-8', script: '''
                        echo [VERIFY] Launching deployed JAR with environment=%ENVIRONMENT%
                        java -Dapp.config="%DEPLOY_DIR%\\config\\%ENVIRONMENT%.properties" -jar "%DEPLOY_DIR%\\music-service-1.0-SNAPSHOT.jar" --once > "%DEPLOY_DIR%\\verify.log" 2>&1
                        set RUN_EXIT=%ERRORLEVEL%
                        type "%DEPLOY_DIR%\\verify.log"

                        if not "%RUN_EXIT%"=="0" (
                            echo [VERIFY ERROR] Application exited with code %RUN_EXIT%
                            goto :rollback
                        )

                        findstr /C:"[SMOKE OK] env=%ENVIRONMENT%" "%DEPLOY_DIR%\\verify.log" > nul
                        if errorlevel 1 (
                            echo [VERIFY ERROR] Smoke check marker [SMOKE OK] env=%ENVIRONMENT% not found!
                            goto :rollback
                        )

                        echo [VERIFY SUCCESS] Deployed application verified in environment %ENVIRONMENT%.
                        exit /b 0

                        :rollback
                        echo [ROLLBACK] Verification failed! Attempting rollback...
                        if exist "%DEPLOY_DIR%\\backup\\previous-music-service.jar" (
                            copy /Y "%DEPLOY_DIR%\\backup\\previous-music-service.jar" "%DEPLOY_DIR%\\music-service-1.0-SNAPSHOT.jar"
                            if errorlevel 1 (
                                echo [ROLLBACK ERROR] Failed to restore previous JAR!
                                exit /b 1
                            )
                            echo [ROLLBACK SUCCESS] Previous JAR restored from backup.
                        ) else (
                            echo [ROLLBACK WARN] No backup JAR found; rollback not possible on first deployment.
                        )
                        exit /b 1
                    '''
                }
            }
        }
    }
}
