package org.inurl.jenkins.plugin;

import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import static org.junit.jupiter.api.Assertions.assertEquals;

@WithJenkins
class PublisherValidationTest {

    @Test
    void validatesRequiredFieldsPathsAndRetryNumbers(JenkinsRule jenkins) {
        OSSPublisher.DescriptorImpl descriptor = jenkins.jenkins.getDescriptorByType(OSSPublisher.DescriptorImpl.class);
        for (String value : new String[] {null, "", "valid"}) {
            FormValidation.Kind expected = value == null || value.isEmpty()
                    ? FormValidation.Kind.ERROR : FormValidation.Kind.OK;
            assertEquals(expected, descriptor.doCheckEndpoint(value).kind);
            assertEquals(expected, descriptor.doCheckAccessKeyId(value).kind);
            assertEquals(expected, descriptor.doCheckAccessKeySecret(value).kind);
            assertEquals(expected, descriptor.doCheckBucketName(value).kind);
        }
        for (String value : new String[] {null, "", "relative", "/absolute"}) {
            FormValidation.Kind expected = "/absolute".equals(value)
                    ? FormValidation.Kind.OK : FormValidation.Kind.ERROR;
            assertEquals(expected, descriptor.doCheckLocalPath(value).kind);
            assertEquals(expected, descriptor.doCheckRemotePath(value).kind);
        }
        for (String value : new String[] {null, "", "0", "3"}) {
            assertEquals(FormValidation.Kind.OK, descriptor.doCheckMaxRetries(value).kind);
        }
        assertEquals(FormValidation.Kind.ERROR, descriptor.doCheckMaxRetries("not-a-number").kind);
        assertEquals(FormValidation.Kind.ERROR, descriptor.doCheckMaxRetries("2147483648").kind);
    }

    @Test
    void unknownLegacyAclSelectsUnspecifiedOption(JenkinsRule jenkins) {
        OSSPublisher.DescriptorImpl descriptor = jenkins.jenkins.getDescriptorByType(OSSPublisher.DescriptorImpl.class);
        ListBoxModel options = descriptor.doFillObjectACLItems("unknown-legacy-value");
        assertEquals(1, options.stream().filter(option -> option.selected).count());
        assertEquals("", options.stream().filter(option -> option.selected).findFirst().get().value);
    }
}
