import com.cloudbees.jenkins.plugins.sshcredentials.impl.BasicSSHUserPrivateKey
import com.cloudbees.plugins.credentials.CredentialsScope
import com.cloudbees.plugins.credentials.SystemCredentialsProvider
import com.cloudbees.plugins.credentials.domains.Domain
import com.cloudbees.plugins.credentials.impl.UsernamePasswordCredentialsImpl
import hudson.model.ParametersDefinitionProperty
import hudson.model.StringParameterDefinition
import hudson.model.User
import hudson.plugins.git.BranchSpec
import hudson.plugins.git.GitSCM
import hudson.plugins.git.UserRemoteConfig
import hudson.security.FullControlOnceLoggedInAuthorizationStrategy
import hudson.security.HudsonPrivateSecurityRealm
import hudson.util.Secret
import jenkins.model.Jenkins
import jenkins.model.JenkinsLocationConfiguration
import org.allurereport.jenkins.tools.AllureCommandlineInstallation
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition
import org.jenkinsci.plugins.workflow.job.WorkflowJob

def jenkins = Jenkins.get()
def secret = { name -> new File("/run/secrets/$name").text.trim() }

def auth = new FullControlOnceLoggedInAuthorizationStrategy()
auth.allowAnonymousRead = false
jenkins.authorizationStrategy = auth
def realm = new HudsonPrivateSecurityRealm(false)
jenkins.securityRealm = realm
if (User.getById('admin', false) == null) {
    realm.createAccount('admin', secret('jenkins-password'))
}
// Сборка ждет деплой, поэтому второму заданию нужен свободный исполнитель.
jenkins.numExecutors = 2
JenkinsLocationConfiguration.get().url = System.getenv('JENKINS_URL')
jenkins.save()

def store = SystemCredentialsProvider.getInstance().store
def scope = CredentialsScope.GLOBAL
def domain = Domain.global()
def key = new BasicSSHUserPrivateKey.DirectEntryPrivateKeySource(secret('id_ed25519') + '\n')
[
    new UsernamePasswordCredentialsImpl(scope, 'nexus_cred', 'Nexus lab-releases',
        'jenkins', secret('nexus-password')),
    new StringCredentialsImpl(scope, 'sonar_token', 'SonarQube spring-health',
        Secret.fromString(secret('sonar-token'))),
    new BasicSSHUserPrivateKey(scope, 'app_ssh', 'root', key, null, 'SSH app')
].each { credential ->
    def previous = store.getCredentials(domain).find { it.id == credential.id }
    if (previous) {
        store.updateCredentials(domain, previous, credential)
    } else {
        store.addCredentials(domain, credential)
    }
}

def allure = jenkins.getDescriptorByType(AllureCommandlineInstallation.DescriptorImpl)
allure.setInstallations(new AllureCommandlineInstallation('allure', '/opt/allure', []))
allure.save()

def remote = new UserRemoteConfig(System.getenv('LAB_REPOSITORY'), null, null, null)
def branch = new BranchSpec('*/' + System.getenv('LAB_BRANCH'))
['deploy', 'build'].each { stage ->
    def name = "lab-5-$stage"
    def job = jenkins.getItem(name) ?: jenkins.createProject(WorkflowJob, name)
    // Jenkins фильтрует переменные окружения до первого чтения Jenkinsfile.deploy.
    if (stage == 'deploy' && !job.getProperty(ParametersDefinitionProperty)) {
        job.addProperty(new ParametersDefinitionProperty([
            new StringParameterDefinition('RELEASE_ID', '', 'Номер сборки и 12 символов хеша коммита'),
            new StringParameterDefinition('SHA256', '', 'SHA-256 файла app.jar из лога сборки')
        ]))
    }
    def scm = new GitSCM([remote], [branch], false, [], null, null, [])
    job.definition = new CpsScmFlowDefinition(scm, "jenkins/Jenkinsfile.$stage")
    job.save()
}
