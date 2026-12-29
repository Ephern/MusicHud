package indi.etern.musichud.client.ui.render.interop.vk;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import icyllis.arc3d.vulkan.VulkanImageMutableState;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkImageMemoryBarrier;
import org.lwjgl.vulkan.VkSubmitInfo;

import java.util.function.IntConsumer;

/** Synchronizes Arc3D render targets with RenderPearl's GENERAL sampled image descriptors. */
final class VulkanImageBarrier {
    private VulkanImageBarrier() {
    }

    static void prepareForRead(VulkanImageMutableState state, IntConsumer submit) {
        int layout = state.getImageLayout();
        if (layout != VK10.VK_IMAGE_LAYOUT_GENERAL) {
            submit.accept(layout);
            // Only publish the new layout after the queue accepted the transition.
            state.setImageLayout(VK10.VK_IMAGE_LAYOUT_GENERAL);
        }
    }

    static void transitionToGeneral(VulkanDevice device, long image, int oldLayout) {
        // The encoder resets its transient pool only after the corresponding graphics queue
        // timeline value completes. Our submission precedes the encoder's signal on that queue.
        VkCommandBuffer commands = device.createCommandEncoder().allocateAndBeginTransientCommandBuffer();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack).sType$Default();
            barrier.oldLayout(oldLayout);
            barrier.newLayout(VK10.VK_IMAGE_LAYOUT_GENERAL);
            barrier.srcQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED);
            barrier.dstQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED);
            barrier.image(image);
            barrier.srcAccessMask(VK10.VK_ACCESS_MEMORY_WRITE_BIT);
            barrier.dstAccessMask(VK10.VK_ACCESS_SHADER_READ_BIT);
            barrier.subresourceRange().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT)
                    .baseMipLevel(0).levelCount(1).baseArrayLayer(0).layerCount(1);
            VK10.vkCmdPipelineBarrier(commands,
                    VK10.VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK10.VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                    0, null, null, barrier);
            VulkanUtils.crashIfFailure(device, VK10.vkEndCommandBuffer(commands),
                    "Failed to end the scene interop barrier");

            // RenderPearl VulkanQueue.Submission.close() ignores VkResult. Check it before updating Arc3D.
            VkSubmitInfo info = VkSubmitInfo.calloc(stack).sType$Default()
                    .pCommandBuffers(stack.pointers(commands));
            VulkanUtils.crashIfFailure(device,
                    VK10.vkQueueSubmit(device.graphicsQueue().vkQueue(), info, VK10.VK_NULL_HANDLE),
                    "Failed to submit the scene interop barrier");
        }
    }
}
